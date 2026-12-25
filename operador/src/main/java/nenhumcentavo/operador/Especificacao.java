package nenhumcentavo.operador;

/** O que a pessoa escreve no YAML. */
public class Especificacao {

    private String servico;
    private String alvo;
    private Golpe golpe = Golpe.Processo;
    private int duracaoSegundos = 60;
    private int intervaloSegundos = 10;
    private int pausaSegundos = 6;
    private int clientes = 24;

    public enum Golpe {
        /** kill -9 em tudo que roda no contêiner. O contêiner reinicia no mesmo pod. */
        Processo,
        /** Apaga o pod sem prazo de despedida. O Kubernetes cria outro no lugar. */
        Pod,
        /** Congela os processos por alguns segundos e depois os deixa continuar. */
        Pausa
    }

    public String getServico() {
        return servico;
    }

    public void setServico(String servico) {
        this.servico = servico;
    }

    public String getAlvo() {
        return alvo;
    }

    public void setAlvo(String alvo) {
        this.alvo = alvo;
    }

    public Golpe getGolpe() {
        return golpe;
    }

    public void setGolpe(Golpe golpe) {
        this.golpe = golpe;
    }

    public int getDuracaoSegundos() {
        return duracaoSegundos;
    }

    public void setDuracaoSegundos(int duracaoSegundos) {
        this.duracaoSegundos = duracaoSegundos;
    }

    public int getIntervaloSegundos() {
        return intervaloSegundos;
    }

    public void setIntervaloSegundos(int intervaloSegundos) {
        this.intervaloSegundos = intervaloSegundos;
    }

    public int getPausaSegundos() {
        return pausaSegundos;
    }

    public void setPausaSegundos(int pausaSegundos) {
        this.pausaSegundos = pausaSegundos;
    }

    public int getClientes() {
        return clientes;
    }

    public void setClientes(int clientes) {
        this.clientes = clientes;
    }
}
