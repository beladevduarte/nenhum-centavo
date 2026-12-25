package nenhumcentavo.carga;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Faz transferências sem parar e anota tudo que o banco confirmou. No fim,
 * volta ao banco e pergunta por cada uma.
 */
public class Carga {

    private static final Duration FOLGA_PARA_RECUPERAR = Duration.ofSeconds(90);

    public static void main(String[] args) throws Exception {
        Resultado resultado = executar(
                URI.create(variavel("SERVICO", "http://localhost:8080")),
                Duration.ofSeconds(Long.parseLong(variavel("DURACAO_SEGUNDOS", "60"))),
                Integer.parseInt(variavel("CLIENTES", "24")),
                Integer.parseInt(variavel("CONTAS", "20")));

        System.out.println(resultado.json());
        entregar(resultado);
    }

    static Resultado executar(URI servico, Duration duracao, int clientes, int contas) throws Exception {
        try (Cliente cliente = new Cliente(servico)) {
            Instant limiteAbertura = Instant.now().plus(FOLGA_PARA_RECUPERAR);
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < contas; i++) {
                ids.add(cliente.abrirConta("Conta " + (i + 1), 1_000_000, limiteAbertura));
            }

            Queue<UUID> confirmadas = new ConcurrentLinkedQueue<>();
            Queue<Long> esperas = new ConcurrentLinkedQueue<>();
            AtomicLong recusadas = new AtomicLong();
            AtomicLong semResposta = new AtomicLong();
            Instant fim = Instant.now().plus(duracao);
            Instant limite = fim.plus(FOLGA_PARA_RECUPERAR);

            emParalelo(clientes, () -> {
                var sorteio = ThreadLocalRandom.current();
                while (Instant.now().isBefore(fim)) {
                    int origem = sorteio.nextInt(ids.size());
                    int destino = (origem + 1 + sorteio.nextInt(ids.size() - 1)) % ids.size();
                    UUID chave = UUID.randomUUID();
                    long comeco = System.nanoTime();
                    switch (cliente.transferir(chave, ids.get(origem), ids.get(destino),
                            sorteio.nextLong(1, 5_001), limite)) {
                        case CONFIRMADA -> {
                            confirmadas.add(chave);
                            // Do primeiro envio até a confirmação, com todas as tentativas no meio.
                            esperas.add(Duration.ofNanos(System.nanoTime() - comeco).toMillis());
                        }
                        case RECUSADA -> recusadas.incrementAndGet();
                        case DESCONHECIDA -> semResposta.incrementAndGet();
                    }
                    Thread.sleep(10);
                }
                return null;
            });

            long retentativas = cliente.retentativas();
            Queue<UUID> aConferir = new ConcurrentLinkedQueue<>(confirmadas);
            AtomicLong sumidas = new AtomicLong();
            Instant limiteConferencia = Instant.now().plus(FOLGA_PARA_RECUPERAR);
            emParalelo(clientes, () -> {
                for (UUID chave = aConferir.poll(); chave != null; chave = aConferir.poll()) {
                    if (cliente.sumiu(chave, limiteConferencia)) {
                        sumidas.incrementAndGet();
                    }
                }
                return null;
            });

            List<Long> ordenadas = esperas.stream().sorted().toList();
            return new Resultado(confirmadas.size(), recusadas.get(), semResposta.get(), retentativas, sumidas.get(),
                    percentil(ordenadas, 99), percentil(ordenadas, 100));
        }
    }

    /** O menor valor que cobre pelo menos essa porcentagem das esperas. */
    static long percentil(List<Long> ordenadas, int porcento) {
        if (ordenadas.isEmpty()) {
            return 0;
        }
        return ordenadas.get(Math.ceilDiv(ordenadas.size() * porcento, 100) - 1);
    }

    private static void emParalelo(int quantos, Callable<Void> tarefa)
            throws InterruptedException, ExecutionException {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Void>> futuros = new ArrayList<>();
            for (int i = 0; i < quantos; i++) {
                futuros.add(executor.submit(tarefa));
            }
            for (Future<Void> futuro : futuros) {
                futuro.get();
            }
        }
    }

    /**
     * O Kubernetes guarda o que for escrito aqui no status do pod, e é de lá
     * que o operador lê. Dispensa volume, banco ou serviço só para isso.
     */
    private static void entregar(Resultado resultado) throws IOException {
        Path destino = Path.of(variavel("ARQUIVO_RESULTADO", "/dev/termination-log"));
        if (Files.isWritable(destino)) {
            Files.writeString(destino, resultado.json());
        }
    }

    private static String variavel(String nome, String padrao) {
        String valor = System.getenv(nome);
        return valor == null || valor.isBlank() ? padrao : valor;
    }
}
