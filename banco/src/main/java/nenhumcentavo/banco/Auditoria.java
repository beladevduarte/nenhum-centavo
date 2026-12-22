package nenhumcentavo.banco;

/**
 * @param centavosEsperados   soma de todos os saldos iniciais
 * @param centavosEncontrados soma de todos os saldos de agora
 * @param cobrancasEmDobro    execuções além da primeira para a mesma chave
 * @param contasDivergentes   contas cujo saldo não bate com os lançamentos
 * @param transferenciasTortas transferências sem exatamente um débito e um crédito iguais
 */
public record Auditoria(
        long transferencias,
        long centavosEsperados,
        long centavosEncontrados,
        long cobrancasEmDobro,
        long contasDivergentes,
        long transferenciasTortas) {
}
