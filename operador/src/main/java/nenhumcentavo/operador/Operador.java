package nenhumcentavo.operador;

import java.io.IOException;
import java.time.Clock;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.RuntimeInfo;
import io.javaoperatorsdk.operator.api.config.LeaderElectionConfigurationBuilder;
import io.javaoperatorsdk.operator.processing.retry.GenericRetry;

public class Operador {

    private static final int PORTA_DE_SAUDE = 8081;

    public static void main(String[] args) throws IOException {
        String namespace = obrigatoria("NAMESPACE");
        String imagemDaCarga = obrigatoria("IMAGEM_CARGA");

        KubernetesClient kubernetes = new KubernetesClientBuilder().build();
        // Duas réplicas, uma trabalhando. Se a líder morrer, a outra assume.
        Operator operador = new Operator(config -> config
                .withKubernetesClient(kubernetes)
                .withLeaderElectionConfiguration(
                        LeaderElectionConfigurationBuilder.aLeaderElectionConfiguration("operador")
                                .withLeaseNamespace(namespace)
                                .build()));
        operador.register(
                new ExperimentoReconciler(new Agressor(kubernetes), new TarefaDeCarga(kubernetes, imagemDaCarga),
                        new Auditoria(), Clock.systemUTC()),
                config -> config.settingNamespace(namespace).withRetry(insistir()));
        operador.installShutdownHook();

        RuntimeInfo estado = new RuntimeInfo(operador);
        Saude.servir(PORTA_DE_SAUDE, () -> estado.isStarted() && estado.allEventSourcesAreHealthy());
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
