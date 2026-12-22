package nenhumcentavo.operador;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.processing.retry.GenericRetry;

public class Operador {

    public static void main(String[] args) {
        String namespace = obrigatoria("NAMESPACE");
        String imagemDaCarga = obrigatoria("IMAGEM_CARGA");

        KubernetesClient kubernetes = new KubernetesClientBuilder().build();
        Operator operador = new Operator(config -> config.withKubernetesClient(kubernetes));
        operador.register(
                new ExperimentoReconciler(new Agressor(kubernetes), new TarefaDeCarga(kubernetes, imagemDaCarga)),
                config -> config.settingNamespace(namespace).withRetry(insistir()));
        operador.start();
    }

    /**
     * O padrão desiste depois de cinco erros e deixaria o experimento parado
     * para sempre. Quem encerra é o prazo do experimento, com um veredito.
     */
    private static GenericRetry insistir() {
        return new GenericRetry()
                .setInitialInterval(1_000)
                .setIntervalMultiplier(1.5)
                .setMaxInterval(5_000)
                .withoutMaxAttempts();
    }

    private static String obrigatoria(String nome) {
        String valor = System.getenv(nome);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Defina a variável " + nome);
        }
        return valor;
    }
}
