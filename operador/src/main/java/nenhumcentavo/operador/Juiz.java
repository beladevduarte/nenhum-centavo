package nenhumcentavo.operador;

import java.util.ArrayList;
import java.util.List;

import nenhumcentavo.operador.Situacao.Veredito;

/**
 * Decide o resultado. Um experimento em que nada foi derrubado, ou em que
 * nenhuma transferência passou, não prova nada e por isso não é aprovado.
 */
final class Juiz {

    record Sentenca(Veredito veredito, String motivo) {
    }

    static Sentenca julgar(int golpes, Relatos.Cliente cliente, Relatos.Banco banco) {
        List<String> problemas = new ArrayList<>();
        if (banco.centavosSumidos() > 0) {
            problemas.add(banco.centavosSumidos() + " centavos sumiram");
        }
        if (banco.centavosSumidos() < 0) {
            problemas.add(-banco.centavosSumidos() + " centavos surgiram do nada");
        }
        if (banco.cobrancasEmDobro() > 0) {
            problemas.add(banco.cobrancasEmDobro() + " cobranças em dobro");
        }
        if (cliente.confirmadasSumidas() > 0) {
            problemas.add(cliente.confirmadasSumidas() + " transferências confirmadas não existem");
        }
        if (banco.contasDivergentes() > 0) {
            problemas.add(banco.contasDivergentes() + " contas não batem com o livro-razão");
        }
        if (banco.transferenciasTortas() > 0) {
            problemas.add(banco.transferenciasTortas() + " transferências com lançamentos incompletos");
        }
        // Cada transferência gravada precisa ter uma resposta correspondente do lado do cliente.
        long executadas = banco.transferencias() - banco.cobrancasEmDobro();
        if (executadas < cliente.confirmadas() - cliente.confirmadasSumidas()) {
            problemas.add("o banco tem " + executadas + " transferências e confirmou " + cliente.confirmadas());
        }
        if (executadas > cliente.confirmadas() + cliente.semResposta()) {
            problemas.add((executadas - cliente.confirmadas() - cliente.semResposta())
                    + " transferências gravadas sem o cliente saber");
        }
        if (!problemas.isEmpty()) {
            return new Sentenca(Veredito.Reprovado, String.join("; ", problemas));
        }

        if (golpes == 0) {
            return new Sentenca(Veredito.Inconclusivo, "Nada foi derrubado");
        }
        if (cliente.confirmadas() == 0) {
            return new Sentenca(Veredito.Inconclusivo, "Nenhuma transferência foi confirmada");
        }
        return new Sentenca(Veredito.Aprovado, "Todo centavo está no lugar"
                + (cliente.semResposta() > 0 ? "; " + cliente.semResposta() + " pedidos ficaram sem resposta" : ""));
    }

    private Juiz() {
    }
}
