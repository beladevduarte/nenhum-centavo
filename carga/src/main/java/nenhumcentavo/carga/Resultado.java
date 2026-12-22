package nenhumcentavo.carga;

record Resultado(long confirmadas, long recusadas, long semResposta, long retentativas, long confirmadasSumidas) {

    String json() {
        return """
                {"confirmadas":%d,"recusadas":%d,"semResposta":%d,"retentativas":%d,"confirmadasSumidas":%d}"""
                .formatted(confirmadas, recusadas, semResposta, retentativas, confirmadasSumidas);
    }
}
