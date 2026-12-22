package nenhumcentavo.banco;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Controle do experimento. Não use.
 *
 * O código parece certo e funciona enquanto nada quebra. Os dois defeitos são
 * comuns: cada comando é confirmado sozinho, sem transação, e a chave do
 * pedido é gravada mas nunca consultada. A pausa faz o papel de uma chamada a
 * outro serviço entre o débito e o crédito.
 */
@Service
@ConditionalOnProperty(name = "banco.modo", havingValue = "INGENUO")
class TransferidorIngenuo implements Transferidor {

    private final JdbcClient jdbc;
    private final BancoProperties propriedades;

    TransferidorIngenuo(JdbcClient jdbc, BancoProperties propriedades) {
        this.jdbc = jdbc;
        this.propriedades = propriedades;
    }

    @Override
    public Recibo transferir(Pedido pedido) {
        if (pedido.origem().equals(pedido.destino())) {
            throw Recusa.mesmaConta();
        }

        int debitadas = jdbc.sql("update conta set saldo = saldo - :valor where id = :id and saldo >= :valor")
                .param("valor", pedido.centavos())
                .param("id", pedido.origem())
                .update();
        if (debitadas == 0) {
            throw Recusa.saldoInsuficiente();
        }

        chamarOutroServico();

        jdbc.sql("update conta set saldo = saldo + :valor where id = :id")
                .param("valor", pedido.centavos())
                .param("id", pedido.destino())
                .update();

        long id = jdbc.sql("""
                insert into transferencia (chave, modo, origem, destino, valor)
                values (:chave, 'INGENUO', :origem, :destino, :valor)
                returning id
                """)
                .param("chave", pedido.chave())
                .param("origem", pedido.origem())
                .param("destino", pedido.destino())
                .param("valor", pedido.centavos())
                .query(Long.class)
                .single();
        lancar(id, pedido.origem(), -pedido.centavos());
        lancar(id, pedido.destino(), pedido.centavos());

        return new Recibo(pedido.chave(), pedido.origem(), pedido.destino(), pedido.centavos(), false);
    }

    private void chamarOutroServico() {
        try {
            Thread.sleep(propriedades.pausaIngenua());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void lancar(long transferencia, long conta, long valor) {
        jdbc.sql("insert into lancamento (transferencia, conta, valor) values (:transferencia, :conta, :valor)")
                .param("transferencia", transferencia)
                .param("conta", conta)
                .param("valor", valor)
                .update();
    }
}
