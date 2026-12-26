package nenhumcentavo.operador;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * O que o operador já fez. Todo o andamento mora aqui, no próprio cluster:
 * se o operador morrer no meio do experimento, o próximo continua do ponto
 * em que ele parou.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Situacao {

    public enum Fase { Preparando, Atacando, Conferindo, Concluido }

    public enum Veredito { Aprovado, Reprovado, Inconclusivo }

    private Fase fase;
    private String inicio;
    /** Como o livro estava antes da carga. O veredito olha só o que mudou depois. */
    private Relatos.Banco antes;
    private String ultimoGolpe;
    /** Quem vai apanhar: anotado antes do golpe, apagado depois da prova. */
    private String vitima;
    private String vitimaConteiner;
    private Integer golpes;
    private Long confirmadas;
    private Long recusadas;
    private Long retentativas;
    private Long semResposta;
    private Long p99Milis;
    private Long maiorEsperaMilis;
    private Long centavosSumidos;
    private Long cobrancasEmDobro;
    private Long confirmadasSumidas;
    private Veredito veredito;
    private String motivo;

    public Fase getFase() {
        return fase;
    }

    public void setFase(Fase fase) {
        this.fase = fase;
    }

    public String getInicio() {
        return inicio;
    }

    public void setInicio(String inicio) {
        this.inicio = inicio;
    }

    public Relatos.Banco getAntes() {
        return antes;
    }

    public void setAntes(Relatos.Banco antes) {
        this.antes = antes;
    }

    public String getUltimoGolpe() {
        return ultimoGolpe;
    }

    public void setUltimoGolpe(String ultimoGolpe) {
        this.ultimoGolpe = ultimoGolpe;
    }

    public String getVitima() {
        return vitima;
    }

    public void setVitima(String vitima) {
        this.vitima = vitima;
    }

    public String getVitimaConteiner() {
        return vitimaConteiner;
    }

    public void setVitimaConteiner(String vitimaConteiner) {
        this.vitimaConteiner = vitimaConteiner;
    }

    public Integer getGolpes() {
        return golpes;
    }

    public void setGolpes(Integer golpes) {
        this.golpes = golpes;
    }

    public Long getConfirmadas() {
        return confirmadas;
    }

    public void setConfirmadas(Long confirmadas) {
        this.confirmadas = confirmadas;
    }

    public Long getRecusadas() {
        return recusadas;
    }

    public void setRecusadas(Long recusadas) {
        this.recusadas = recusadas;
    }

    public Long getRetentativas() {
        return retentativas;
    }

    public void setRetentativas(Long retentativas) {
        this.retentativas = retentativas;
    }

    public Long getSemResposta() {
        return semResposta;
    }

    public void setSemResposta(Long semResposta) {
        this.semResposta = semResposta;
    }

    public Long getP99Milis() {
        return p99Milis;
    }

    public void setP99Milis(Long p99Milis) {
        this.p99Milis = p99Milis;
    }

    public Long getMaiorEsperaMilis() {
        return maiorEsperaMilis;
    }

    public void setMaiorEsperaMilis(Long maiorEsperaMilis) {
        this.maiorEsperaMilis = maiorEsperaMilis;
    }

    public Long getCentavosSumidos() {
        return centavosSumidos;
    }

    public void setCentavosSumidos(Long centavosSumidos) {
        this.centavosSumidos = centavosSumidos;
    }

    public Long getCobrancasEmDobro() {
        return cobrancasEmDobro;
    }

    public void setCobrancasEmDobro(Long cobrancasEmDobro) {
        this.cobrancasEmDobro = cobrancasEmDobro;
    }

    public Long getConfirmadasSumidas() {
        return confirmadasSumidas;
    }

    public void setConfirmadasSumidas(Long confirmadasSumidas) {
        this.confirmadasSumidas = confirmadasSumidas;
    }

    public Veredito getVeredito() {
        return veredito;
    }

    public void setVeredito(Veredito veredito) {
        this.veredito = veredito;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }
}
