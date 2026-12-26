package nenhumcentavo.carga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CargaTest {

    HttpServer servidor;
    URI endereco;

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        servidor.start();
        endereco = URI.create("http://localhost:" + servidor.getAddress().getPort());
    }

    @AfterEach
    void derrubar() {
        servidor.stop(0);
    }

    @Test
    void repeteComAMesmaChaveAteTerResposta() throws Exception {
        List<String> corpos = new CopyOnWriteArrayList<>();
        servidor.createContext("/transferencias", troca -> {
            corpos.add(new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            switch (corpos.size()) {
                case 1 -> troca.close();
                case 2 -> responder(troca, 503);
                default -> responder(troca, 201);
            }
        });

        try (Cliente cliente = new Cliente(endereco)) {
            var resposta = cliente.transferir(UUID.randomUUID(), 1, 2, 100, Instant.now().plusSeconds(20));

            assertEquals(Cliente.Resposta.CONFIRMADA, resposta);
            assertEquals(2, cliente.retentativas());
        }
        assertEquals(3, corpos.size());
        assertEquals(1, corpos.stream().distinct().count());
    }

    @Test
    void recusaNaoERepetida() throws Exception {
        servidor.createContext("/transferencias", troca -> responder(troca, 409));

        try (Cliente cliente = new Cliente(endereco)) {
            assertEquals(Cliente.Resposta.RECUSADA,
                    cliente.transferir(UUID.randomUUID(), 1, 2, 100, Instant.now().plusSeconds(20)));
            assertEquals(0, cliente.retentativas());
        }
    }

    @Test
    void denunciaBancoQueConfirmaENaoGrava() throws Exception {
        AtomicInteger contas = new AtomicInteger();
        servidor.createContext("/contas", troca -> {
            troca.getResponseHeaders().add("Location", "/contas/" + contas.incrementAndGet());
            responder(troca, 201);
        });
        servidor.createContext("/transferencias",
                troca -> responder(troca, troca.getRequestMethod().equals("POST") ? 201 : 404));

        Resultado resultado = Carga.executar(endereco, Duration.ofMillis(300), 2, 3);

        assertTrue(resultado.confirmadas() > 0);
        assertEquals(resultado.confirmadas(), resultado.confirmadasSumidas());
    }

    /** Só 204 e 404 respondem à pergunta. Qualquer outra resposta não prova que a transferência existe. */
    @Test
    void respostaEstranhaNaConferenciaNaoContaComoGravada() throws Exception {
        servidor.createContext("/transferencias", troca -> responder(troca, 400));

        try (Cliente cliente = new Cliente(endereco)) {
            assertThrows(IllegalStateException.class,
                    () -> cliente.sumiu(UUID.randomUUID(), Instant.now().plusSeconds(5)));
        }
    }

    @Test
    void percentilCobreAParteCertaDasEsperas() {
        List<Long> esperas = LongStream.rangeClosed(1, 200).boxed().toList();

        assertEquals(198, Carga.percentil(esperas, 99));
        assertEquals(200, Carga.percentil(esperas, 100));
        assertEquals(7, Carga.percentil(List.of(7L), 99));
        assertEquals(0, Carga.percentil(List.of(), 99));
    }

    @Test
    void oRelatoSaiEmUmaLinhaDeJson() {
        assertEquals("{\"confirmadas\":1,\"recusadas\":2,\"semResposta\":3,\"retentativas\":4,"
                + "\"confirmadasSumidas\":5,\"p99Milis\":6,\"maiorEsperaMilis\":7}",
                new Resultado(1, 2, 3, 4, 5, 6, 7).json());
    }

    private static void responder(HttpExchange troca, int status) throws IOException {
        troca.getRequestBody().readAllBytes();
        troca.sendResponseHeaders(status, -1);
        troca.close();
    }
}
