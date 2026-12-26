package nenhumcentavo.carga;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Um cliente que não aceita silêncio como resposta: enquanto o resultado for
 * desconhecido, repete o mesmo pedido com a mesma chave.
 */
class Cliente implements AutoCloseable {

    enum Resposta { CONFIRMADA, RECUSADA, DESCONHECIDA }

    private static final Duration LIMITE_POR_PEDIDO = Duration.ofSeconds(3);

    private final URI servico;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(1))
            .build();
    private final AtomicLong retentativas = new AtomicLong();

    Cliente(URI servico) {
        this.servico = servico;
    }

    long abrirConta(String titular, long centavos, Instant limite) throws InterruptedException {
        String corpo = "{\"titular\":\"%s\",\"centavos\":%d}".formatted(titular, centavos);
        HttpResponse<Void> resposta = insistir(post("/contas", corpo), limite);
        if (resposta == null || resposta.statusCode() != 201) {
            throw new IllegalStateException("Não foi possível abrir a conta " + titular);
        }
        String caminho = resposta.headers().firstValue("Location").orElseThrow();
        return Long.parseLong(caminho.substring(caminho.lastIndexOf('/') + 1));
    }

    Resposta transferir(UUID chave, long origem, long destino, long centavos, Instant limite)
            throws InterruptedException {
        String corpo = "{\"chave\":\"%s\",\"origem\":%d,\"destino\":%d,\"centavos\":%d}"
                .formatted(chave, origem, destino, centavos);
        HttpResponse<Void> resposta = insistir(post("/transferencias", corpo), limite);
        if (resposta == null) {
            return Resposta.DESCONHECIDA;
        }
        return resposta.statusCode() < 300 ? Resposta.CONFIRMADA : Resposta.RECUSADA;
    }

    /** Verdadeiro só quando o banco afirma que a transferência não existe. */
    boolean sumiu(UUID chave, Instant limite) throws InterruptedException {
        HttpRequest pedido = HttpRequest.newBuilder(servico.resolve("/transferencias/" + chave))
                .timeout(LIMITE_POR_PEDIDO).GET().build();
        HttpResponse<Void> resposta = insistir(pedido, limite);
        if (resposta == null) {
            throw new IllegalStateException("O banco não voltou a tempo da conferência");
        }
        return switch (resposta.statusCode()) {
            case 204 -> false;
            case 404 -> true;
            default -> throw new IllegalStateException("Resposta inesperada na conferência: " + resposta.statusCode());
        };
    }

    long retentativas() {
        return retentativas.get();
    }

    private HttpRequest post(String caminho, String corpo) {
        return HttpRequest.newBuilder(servico.resolve(caminho))
                .timeout(LIMITE_POR_PEDIDO)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(corpo))
                .build();
    }

    private HttpResponse<Void> insistir(HttpRequest pedido, Instant limite) throws InterruptedException {
        long espera = 50;
        while (true) {
            try {
                HttpResponse<Void> resposta = http.send(pedido, BodyHandlers.discarding());
                if (resposta.statusCode() < 500) {
                    return resposta;
                }
            } catch (IOException e) {
                // Conexão caiu ou demorou demais. O pedido pode ter sido executado ou não.
            }
            if (Instant.now().isAfter(limite)) {
                return null;
            }
            retentativas.incrementAndGet();
            Thread.sleep(espera / 2 + ThreadLocalRandom.current().nextLong(espera));
            espera = Math.min(espera * 2, 1_000);
        }
    }

    @Override
    public void close() {
        http.close();
    }
}
