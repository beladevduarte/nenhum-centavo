package nenhumcentavo.banco;

import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tudo acontece em uma transação do PostgreSQL: ou a transferência inteira
 * existe, ou nada dela existe. Não há instante em que o dinheiro saiu de uma
 * conta e ainda não chegou na outra, mesmo que o processo morra no meio.
 */
@Service
@ConditionalOnProperty(name = "banco.modo", havingValue = "SEGURO", matchIfMissing = true)
class TransferidorSeguro implements Transferidor {

    private final JdbcClient jdbc;

    TransferidorSeguro(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public Recibo transferir(Pedido pedido) {
        if (pedido.origem().equals(pedido.destino())) {
            throw Recusa.mesmaConta();
        }

        limitarEsperas();
        travarContas(pedido);

        // Se outra réplica estiver gravando a mesma chave, o insert espera ela
        // terminar. Depois, ou grava, ou descobre que já estava feito.
        Optional<Long> nova = jdbc.sql("""
                insert into transferencia (chave, modo, origem, destino, valor)
                values (:chave, 'SEGURO', :origem, :destino, :valor)
                on conflict (chave) where modo = 'SEGURO' do nothing
                returning id
                """)
                .param("chave", pedido.chave())
                .param("origem", pedido.origem())
                .param("destino", pedido.destino())
                .param("valor", pedido.centavos())
                .query(Long.class)
                .optional();

        if (nova.isEmpty()) {
            return repetir(pedido);
        }

        int debitadas = jdbc.sql("update conta set saldo = saldo - :valor where id = :id and saldo >= :valor")
                .param("valor", pedido.centavos())
                .param("id", pedido.origem())
                .update();
        if (debitadas == 0) {
            // A exceção desfaz também o registro da chave: o cliente pode
            // tentar de novo quando houver saldo.
            throw Recusa.saldoInsuficiente();
        }
        jdbc.sql("update conta set saldo = saldo + :valor where id = :id")
                .param("valor", pedido.centavos())
                .param("id", pedido.destino())
                .update();

        lancar(nova.get(), pedido.origem(), -pedido.centavos());
        lancar(nova.get(), pedido.destino(), pedido.centavos());

        return new Recibo(pedido.chave(), pedido.origem(), pedido.destino(), pedido.centavos(), false);
    }

    /**
     * Um servidor pode congelar com a transação aberta e as contas travadas.
     * Depois de três segundos parado, o PostgreSQL encerra a transação dele e
     * solta as contas. Quando o servidor acordar, o commit falha e nada fica
     * pela metade. Os limites valem só para esta transação.
     */
    private void limitarEsperas() {
        jdbc.sql("""
                select set_config('lock_timeout', '2s', true),
                       set_config('idle_in_transaction_session_timeout', '3s', true)
                """)
                .query((linha, n) -> linha.getString(1))
                .single();
    }

    /**
     * Sempre na ordem do id. Sem isso, A→B e B→A ao mesmo tempo travariam uma
     * à outra. "No key update" basta e não briga com as chaves estrangeiras.
     */
    private void travarContas(Pedido pedido) {
        int encontradas = jdbc.sql("""
                select id from conta where id in (:origem, :destino)
                order by id for no key update
                """)
                .param("origem", pedido.origem())
                .param("destino", pedido.destino())
                .query(Long.class)
                .list()
                .size();
        if (encontradas != 2) {
            throw Recusa.contaInexistente();
        }
    }

    private Recibo repetir(Pedido pedido) {
        Recibo gravado = jdbc.sql("""
                select chave, origem, destino, valor from transferencia
                where chave = :chave and modo = 'SEGURO'
                """)
                .param("chave", pedido.chave())
                .query((linha, n) -> new Recibo(
                        linha.getObject("chave", UUID.class),
                        linha.getLong("origem"),
                        linha.getLong("destino"),
                        linha.getLong("valor"),
                        true))
                .single();

        boolean mesmoPedido = gravado.origem() == pedido.origem()
                && gravado.destino() == pedido.destino()
                && gravado.centavos() == pedido.centavos();
        if (!mesmoPedido) {
            throw Recusa.chaveReutilizada();
        }
        return gravado;
    }

    private void lancar(long transferencia, long conta, long valor) {
        jdbc.sql("insert into lancamento (transferencia, conta, valor) values (:transferencia, :conta, :valor)")
                .param("transferencia", transferencia)
                .param("conta", conta)
                .param("valor", valor)
                .update();
    }
}
