package nenhumcentavo.banco;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** O contrato que o cliente enxerga: o status diz se vale a pena repetir. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0", "management.prometheus.metrics.export.enabled=true"})
@Import(BancoDeTeste.class)
class ApiTest {

    @Value("${local.server.port}")
    int porta;
    @Value("${local.management.port}")
    int portaDeGestao;
    @Autowired
    JdbcClient jdbc;

    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void primeiraVezCriaERepetirDevolveOMesmoRecibo() throws Exception {
        long ana = conta(10_000);
        long bia = conta(0);
        UUID chave = UUID.randomUUID();

        assertThat(transferir(chave, ana, bia, 100).statusCode()).isEqualTo(201);
        var segunda = transferir(chave, ana, bia, 100);

        assertThat(segunda.statusCode()).isEqualTo(200);
        assertThat(segunda.body()).contains("\"repetida\":true");
        assertThat(get(porta, "/transferencias/" + chave).statusCode()).isEqualTo(204);
        assertThat(get(porta, "/transferencias/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }

    @Test
    void recusasSaoDefinitivasENuncaViram503() throws Exception {
        long ana = conta(10);
        long cheia = conta(Long.MAX_VALUE);

        assertThat(transferir(UUID.randomUUID(), ana, cheia, 11).statusCode()).isEqualTo(409);
        assertThat(transferir(UUID.randomUUID(), ana, 999_999, 1).statusCode()).isEqualTo(404);
        assertThat(transferir(UUID.randomUUID(), ana, ana, 1).statusCode()).isEqualTo(422);
        assertThat(transferir(UUID.randomUUID(), ana, cheia, 0).statusCode()).isEqualTo(400);
        // Estoura o tamanho do número no PostgreSQL.
        assertThat(transferir(UUID.randomUUID(), ana, cheia, 1).statusCode()).isEqualTo(422);
        assertThat(post("/contas", "{\"titular\":\"Rica\",\"centavos\":1000000000000001}").statusCode()).isEqualTo(400);

        jdbc.sql("delete from conta where id = :id").param("id", cheia).update();
    }

    /** Cortar a fração moveria um valor diferente do que foi pedido. */
    @Test
    void centavoQuebradoERecusadoEmVezDeCortado() throws Exception {
        long ana = conta(1_000);
        long bia = conta(0);

        var resposta = post("/transferencias", "{\"chave\":\"%s\",\"origem\":%d,\"destino\":%d,\"centavos\":100.9}"
                .formatted(UUID.randomUUID(), ana, bia));

        assertThat(resposta.statusCode()).isEqualTo(400);
        assertThat(get(porta, "/contas/" + ana).body()).contains("\"centavos\":1000");
        assertThat(post("/contas", "{\"titular\":\"Meia\",\"centavos\":10.5}").statusCode()).isEqualTo(400);
    }

    @Test
    void sondasNaPortaDaApiEMetricasSoNaDeGestao() throws Exception {
        transferir(UUID.randomUUID(), conta(100), conta(0), 1);

        assertThat(get(porta, "/livez").statusCode()).isEqualTo(200);
        assertThat(get(porta, "/readyz").statusCode()).isEqualTo(200);
        assertThat(get(porta, "/actuator/prometheus").statusCode()).isEqualTo(404);
        assertThat(get(portaDeGestao, "/actuator/prometheus").body())
                .contains("banco_transferencias_total{", "resultado=\"nova\"");
    }

    private HttpResponse<String> transferir(UUID chave, long origem, long destino, long centavos)
            throws IOException, InterruptedException {
        return post("/transferencias", "{\"chave\":\"%s\",\"origem\":%d,\"destino\":%d,\"centavos\":%d}"
                .formatted(chave, origem, destino, centavos));
    }

    private HttpResponse<String> post(String caminho, String corpo) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(corpo)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> get(int porta, String caminho) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho)).build(),
                BodyHandlers.ofString());
    }

    private long conta(long centavos) {
        return jdbc.sql("insert into conta (titular, saldo_inicial, saldo) values ('teste', :c, :c) returning id")
                .param("c", centavos).query(Long.class).single();
    }
}
