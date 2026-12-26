package nenhumcentavo.operador;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Os dois lados da história: o que o cliente viu e o que o banco tem gravado. */
final class Relatos {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Cliente(long confirmadas, long recusadas, long semResposta, long retentativas, long confirmadasSumidas,
                   long p99Milis, long maiorEsperaMilis) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Banco(long transferencias, long centavosEsperados, long centavosEncontrados,
                 long cobrancasEmDobro, long contasDivergentes, long transferenciasTortas) {

        long centavosSumidos() {
            return centavosEsperados - centavosEncontrados;
        }

        /** Só o que mudou desde a outra auditoria. O livro guarda também os experimentos anteriores. */
        Banco desde(Banco antes) {
            return new Banco(
                    transferencias - antes.transferencias,
                    centavosEsperados - antes.centavosEsperados,
                    centavosEncontrados - antes.centavosEncontrados,
                    cobrancasEmDobro - antes.cobrancasEmDobro,
                    contasDivergentes - antes.contasDivergentes,
                    transferenciasTortas - antes.transferenciasTortas);
        }
    }

    private Relatos() {
    }
}
