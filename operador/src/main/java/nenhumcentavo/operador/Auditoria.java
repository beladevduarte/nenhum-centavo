package nenhumcentavo.operador;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Optional;

import io.fabric8.kubernetes.client.utils.Serialization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Pergunta ao banco se as contas fecham. */
class Auditoria {

    private static final Logger log = LoggerFactory.getLogger(Auditoria.class);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    /** Vazio enquanto o banco não conseguir responder. */
    Optional<Relatos.Banco> pedir(String servico) throws InterruptedException {
        HttpRequest pedido = HttpRequest.newBuilder(URI.create("http://" + servico + ":8080/auditoria"))
                .timeout(Duration.ofSeconds(30)).build();
        try {
            HttpResponse<String> resposta = http.send(pedido, BodyHandlers.ofString());
            return resposta.statusCode() == 200
                    ? Optional.of(Serialization.unmarshal(resposta.body(), Relatos.Banco.class))
                    : Optional.empty();
        } catch (IOException e) {
            log.info("Auditoria ainda indisponível em {}: {}", servico, e.toString());
            return Optional.empty();
        }
    }
}
