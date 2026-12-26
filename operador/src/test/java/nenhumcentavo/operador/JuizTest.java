package nenhumcentavo.operador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import nenhumcentavo.operador.Situacao.Veredito;
import org.junit.jupiter.api.Test;

class JuizTest {

    static final Relatos.Cliente CLIENTE_SATISFEITO = new Relatos.Cliente(100, 0, 0, 7, 0, 20, 900);
    static final Relatos.Banco LIVRO_FECHADO = new Relatos.Banco(100, 5_000, 5_000, 0, 0, 0);

    @Test
    void aprovaQuandoTudoBate() {
        assertEquals(Veredito.Aprovado, Juiz.julgar(5, CLIENTE_SATISFEITO, LIVRO_FECHADO).veredito());
    }

    @Test
    void umCentavoAMenosReprova() {
        var sentenca = Juiz.julgar(5, CLIENTE_SATISFEITO, new Relatos.Banco(100, 5_000, 4_999, 0, 0, 0));

        assertEquals(Veredito.Reprovado, sentenca.veredito());
        assertTrue(sentenca.motivo().contains("1 centavos sumiram"));
    }

    @Test
    void umCentavoAMaisTambemReprova() {
        assertEquals(Veredito.Reprovado,
                Juiz.julgar(5, CLIENTE_SATISFEITO, new Relatos.Banco(100, 5_000, 5_001, 0, 0, 0)).veredito());
    }

    @Test
    void cobrancaEmDobroReprova() {
        assertEquals(Veredito.Reprovado,
                Juiz.julgar(5, CLIENTE_SATISFEITO, new Relatos.Banco(100, 5_000, 5_000, 1, 0, 0)).veredito());
    }

    @Test
    void confirmacaoFalsaReprova() {
        assertEquals(Veredito.Reprovado,
                Juiz.julgar(5, new Relatos.Cliente(100, 0, 0, 7, 1, 20, 900), LIVRO_FECHADO).veredito());
    }

    /** Um serviço que responde uma auditoria vazia não pode ser aprovado. */
    @Test
    void confirmarMaisDoQueEstaGravadoReprova() {
        assertEquals(Veredito.Reprovado,
                Juiz.julgar(5, CLIENTE_SATISFEITO, new Relatos.Banco(0, 0, 0, 0, 0, 0)).veredito());
    }

    @Test
    void gravarSemOClienteSaberReprova() {
        var gravouUmaAMais = new Relatos.Banco(101, 5_000, 5_000, 0, 0, 0);

        assertEquals(Veredito.Reprovado, Juiz.julgar(5, CLIENTE_SATISFEITO, gravouUmaAMais).veredito());
        // Quem ficou sem resposta não sabe se foi executado: aí uma a mais é possível.
        var sentenca = Juiz.julgar(5, new Relatos.Cliente(100, 0, 1, 7, 0, 20, 900), gravouUmaAMais);
        assertEquals(Veredito.Aprovado, sentenca.veredito());
        assertTrue(sentenca.motivo().contains("1 pedidos ficaram sem resposta"));
    }

    @Test
    void semGolpeOuSemTransferenciaNaoProvaNada() {
        assertEquals(Veredito.Inconclusivo, Juiz.julgar(0, CLIENTE_SATISFEITO, LIVRO_FECHADO).veredito());
        assertEquals(Veredito.Inconclusivo,
                Juiz.julgar(5, new Relatos.Cliente(0, 0, 0, 0, 0, 0, 0),
                        new Relatos.Banco(0, 5_000, 5_000, 0, 0, 0)).veredito());
    }
}
