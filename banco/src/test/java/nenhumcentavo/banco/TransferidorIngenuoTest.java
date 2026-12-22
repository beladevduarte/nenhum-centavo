package nenhumcentavo.banco;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Garante que o controle continua com os defeitos que o experimento precisa achar.
 */
@SpringBootTest(properties = "banco.modo=INGENUO")
@Import(BancoDeTeste.class)
class TransferidorIngenuoTest {

    @Autowired
    Transferidor transferidor;
    @Autowired
    Auditor auditor;
    @Autowired
    JdbcClient jdbc;

    @Test
    void semFalhasPareceCertoMasRepetirCobraEmDobro() {
        long ana = conta();
        long bia = conta();
        Pedido pedido = new Pedido(UUID.randomUUID(), ana, bia, 1_000L);

        transferidor.transferir(pedido);
        assertThat(auditor.auditar()).isEqualTo(new Auditoria(1, 20_000, 20_000, 0, 0, 0));

        transferidor.transferir(pedido);
        assertThat(auditor.auditar().cobrancasEmDobro()).isEqualTo(1);
    }

    private long conta() {
        return jdbc.sql("insert into conta (titular, saldo_inicial, saldo) values ('teste', 10000, 10000) returning id")
                .query(Long.class).single();
    }
}
