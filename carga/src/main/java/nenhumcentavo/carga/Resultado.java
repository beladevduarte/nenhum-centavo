package nenhumcentavo.carga;

record Resultado(long confirmadas, long recusadas, long semResposta, long retentativas, long confirmadasSumidas,
                 long p99Milis, long maiorEsperaMilis) {

    String json() {
        return """
                {"confirmadas":%d,"recusadas":%d,"semResposta":%d,"retentativas":%d,"confirmadasSumidas":%d,\
                "p99Milis":%d,"maiorEsperaMilis":%d}"""
                .formatted(confirmadas, recusadas, semResposta, retentativas, confirmadasSumidas,
                        p99Milis, maiorEsperaMilis);
    }
}
