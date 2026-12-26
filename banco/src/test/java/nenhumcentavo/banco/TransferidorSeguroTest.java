package nenhumcentavo.banco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(BancoDeTeste.class)
class TransferidorSeguroTest {

    @Autowired
    Transferidor transferidor;
    @Autowired
    Auditor auditor;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transacao;

    long ana;
    long bia;

    @BeforeEach
    void prepararContas() {
        // O livro não aceita nem ser esvaziado, então a limpeza desliga os gatilhos.
        semGatilhos("truncate conta, transferencia, lancamento restart identity cascade");
        ana = conta(10_000);
        bia = conta(10_000);
    }

    @Test
    void transfereEOLivroFecha() {
        Recibo recibo = transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 2_550L));

        assertThat(recibo.repetida()).isFalse();
        assertThat(saldo(ana)).isEqualTo(7_450);
        assertThat(saldo(bia)).isEqualTo(12_550);
        conferirLivro(1);
    }

    @Test
    void repetirAMesmaChaveNaoCobraDeNovo() {
        Pedido pedido = new Pedido(UUID.randomUUID(), ana, bia, 1_000L);

        transferidor.transferir(pedido);
        Recibo segunda = transferidor.transferir(pedido);

        assertThat(segunda.repetida()).isTrue();
        assertThat(saldo(ana)).isEqualTo(9_000);
        conferirLivro(1);
    }

    @Test
    void mesmaChaveAoMesmoTempoExecutaUmaVezSo() throws Exception {
        Pedido pedido = new Pedido(UUID.randomUUID(), ana, bia, 1_000L);

        List<Recibo> recibos = emParalelo(30, () -> transferidor.transferir(pedido));

        assertThat(recibos).filteredOn(r -> !r.repetida()).hasSize(1);
        assertThat(saldo(ana)).isEqualTo(9_000);
        conferirLivro(1);
    }

    @Test
    void chaveUsadaComOutroValorERecusada() {
        UUID chave = UUID.randomUUID();
        transferidor.transferir(new Pedido(chave, ana, bia, 1_000L));

        assertThatThrownBy(() -> transferidor.transferir(new Pedido(chave, ana, bia, 9_000L)))
                .isInstanceOf(Recusa.class).hasMessageContaining("Chave já usada");
        assertThat(saldo(ana)).isEqualTo(9_000);
    }

    @Test
    void semSaldoNadaFicaGravado() {
        assertThatThrownBy(() -> transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 10_001L)))
                .isInstanceOf(Recusa.class).hasMessageContaining("Saldo insuficiente");

        assertThat(saldo(ana)).isEqualTo(10_000);
        conferirLivro(0);
    }

    @Test
    void contaInexistenteERecusada() {
        assertThatThrownBy(() -> transferidor.transferir(new Pedido(UUID.randomUUID(), ana, 999L, 1L)))
                .isInstanceOf(Recusa.class).hasMessageContaining("Conta inexistente");
    }

    @Test
    void idaEVoltaAoMesmoTempoNaoTravam() throws Exception {
        emParalelo(400, () -> {
            boolean ida = ThreadLocalRandom.current().nextBoolean();
            return transferidor.transferir(
                    new Pedido(UUID.randomUUID(), ida ? ana : bia, ida ? bia : ana, 1L));
        });

        assertThat(saldo(ana) + saldo(bia)).isEqualTo(20_000);
        conferirLivro(400);
    }

    @Test
    void auditoriaPercebeSaldoAdulterado() {
        jdbc.sql("update conta set saldo = saldo - 1 where id = :id").param("id", ana).update();

        Auditoria auditoria = auditor.auditar();

        assertThat(auditoria.centavosEncontrados()).isEqualTo(auditoria.centavosEsperados() - 1);
        assertThat(auditoria.contasDivergentes()).isEqualTo(1);
    }

    @Test
    void auditoriaPercebeLancamentoApagado() {
        transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 100L));
        semGatilhos("delete from lancamento where valor < 0");

        assertThat(auditor.auditar().transferenciasTortas()).isEqualTo(1);
    }

    /** O total fecha e os saldos batem com o livro, mas quem recebeu não foi o destino. */
    @Test
    void auditoriaPercebeCreditoNaContaErrada() {
        long caio = conta(0);
        transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 100L));
        semGatilhos("update lancamento set conta = %d where valor > 0".formatted(caio));
        jdbc.sql("update conta set saldo = saldo - 100 where id = :id").param("id", bia).update();
        jdbc.sql("update conta set saldo = saldo + 100 where id = :id").param("id", caio).update();

        assertThat(auditor.auditar()).isEqualTo(new Auditoria(1, 20_000, 20_000, 0, 0, 1));
    }

    @Test
    void oLivroNaoAceitaCorrecaoNemExclusao() {
        transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 100L));

        for (String comando : List.of(
                "update lancamento set valor = valor * 2", "delete from lancamento",
                "update transferencia set valor = 1", "delete from transferencia",
                "truncate lancamento", "truncate conta cascade")) {
            assertThatThrownBy(() -> jdbc.sql(comando).update()).hasStackTraceContaining("só aceita inclusões");
        }
        conferirLivro(1);
    }

    @Test
    void contaTravadaPorOutroNaoSeguraOPedidoParaSempre() {
        transacao.executeWithoutResult(status -> {
            jdbc.sql("select id from conta where id = :id for update").param("id", ana).query(Long.class).single();

            try (var outro = Executors.newSingleThreadExecutor()) {
                var pedido = outro.submit(
                        () -> transferidor.transferir(new Pedido(UUID.randomUUID(), ana, bia, 100L)));
                assertThatThrownBy(() -> pedido.get(10, TimeUnit.SECONDS)).hasStackTraceContaining("lock timeout");
            }
        });
        conferirLivro(0);
    }

    /** O servidor congela depois de mexer nos saldos e antes do commit. */
    @Test
    void servidorCongeladoSoltaAsContasENaoGravaAoAcordar() {
        Pedido congelado = new Pedido(UUID.randomUUID(), ana, bia, 1_000L);

        assertThatThrownBy(() -> transacao.executeWithoutResult(status -> {
            transferidor.transferir(congelado);
            dormir(4_500);
        })).isInstanceOfAny(TransactionException.class, DataAccessException.class);

        conferirLivro(0);
        // O cliente repete a mesma chave em outro servidor e a transferência acontece uma vez.
        assertThat(transferidor.transferir(congelado).repetida()).isFalse();
        assertThat(saldo(ana)).isEqualTo(9_000);
        conferirLivro(1);
    }

    private void semGatilhos(String comando) {
        transacao.executeWithoutResult(status -> {
            for (String tabela : List.of("lancamento", "transferencia")) {
                jdbc.sql("alter table " + tabela + " disable trigger user").update();
            }
            jdbc.sql(comando).update();
            for (String tabela : List.of("lancamento", "transferencia")) {
                jdbc.sql("alter table " + tabela + " enable trigger user").update();
            }
        });
    }

    private static void dormir(long milis) {
        try {
            Thread.sleep(milis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void conferirLivro(long transferencias) {
        assertThat(auditor.auditar()).isEqualTo(new Auditoria(transferencias, 20_000, 20_000, 0, 0, 0));
    }

    private long conta(long centavos) {
        return jdbc.sql("insert into conta (titular, saldo_inicial, saldo) values ('teste', :c, :c) returning id")
                .param("c", centavos).query(Long.class).single();
    }

    private long saldo(long id) {
        return jdbc.sql("select saldo from conta where id = :id").param("id", id).query(Long.class).single();
    }

    private static <T> List<T> emParalelo(int vezes, Callable<T> tarefa) throws Exception {
        // Doze por vez: mais que o pool de conexões, sem estourar a espera por uma.
        try (var executor = Executors.newFixedThreadPool(12)) {
            List<Future<T>> futuros = new ArrayList<>();
            for (int i = 0; i < vezes; i++) {
                futuros.add(executor.submit(tarefa));
            }
            List<T> resultados = new ArrayList<>();
            for (Future<T> futuro : futuros) {
                resultados.add(futuro.get());
            }
            return resultados;
        }
    }
}
