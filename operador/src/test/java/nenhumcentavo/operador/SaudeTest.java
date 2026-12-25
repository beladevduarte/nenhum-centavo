package nenhumcentavo.operador;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class SaudeTest {

    @Test
    void acompanhaOEstadoDoOperador() throws Exception {
        AtomicBoolean estaBem = new AtomicBoolean();
        var servidor = Saude.servir(0, estaBem::get);
        try {
            URI endereco = URI.create("http://localhost:" + servidor.getAddress().getPort() + "/saude");

            assertEquals(503, status(endereco));
            estaBem.set(true);
            assertEquals(200, status(endereco));
        } finally {
            servidor.stop(0);
        }
    }

    private static int status(URI endereco) throws Exception {
        return HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(endereco).build(), BodyHandlers.discarding()).statusCode();
    }
}
