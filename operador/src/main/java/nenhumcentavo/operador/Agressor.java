package nenhumcentavo.operador;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.ExecWatch;
import io.fabric8.kubernetes.client.readiness.Readiness;

/** Escolhe um pod saudável por sorteio e bate nele até ver que caiu. */
class Agressor {

    /** Um contêiner específico. Quando ele reinicia, o identificador muda. */
    record Vitima(String pod, String conteiner) {
    }

    enum Desfecho {
        /** Há prova de que o golpe pegou. */
        Acertou,
        /** A vítima deixou de existir antes do golpe. Escolha outra. */
        Perdeu,
        /** Não há prova ainda. Tente de novo. */
        Incerto
    }

    private static final Duration ESPERA_PELA_QUEDA = Duration.ofSeconds(10);

    private final KubernetesClient kubernetes;

    Agressor(KubernetesClient kubernetes) {
        this.kubernetes = kubernetes;
    }

    /** Vazio se não há nenhum pod de pé. */
    Optional<Vitima> escolher(String namespace, String alvo) {
        List<Vitima> saudaveis = kubernetes.pods().inNamespace(namespace).withLabel("app", alvo).list().getItems()
                .stream()
                .filter(pod -> pod.getMetadata().getDeletionTimestamp() == null)
                .filter(Readiness::isPodReady)
                .flatMap(pod -> conteinerDePe(pod)
                        .map(conteiner -> new Vitima(pod.getMetadata().getName(), conteiner)).stream())
                .toList();
        return saudaveis.isEmpty()
                ? Optional.empty()
                : Optional.of(saudaveis.get(ThreadLocalRandom.current().nextInt(saudaveis.size())));
    }

    /**
     * Pode ser chamado de novo para a mesma vítima. Se ela já caiu, o golpe
     * anterior funcionou e só faltava anotar: é o que acontece quando o
     * operador derruba a si mesmo.
     */
    Desfecho golpear(String namespace, Vitima vitima, Especificacao spec) throws InterruptedException {
        boolean jaCaiu = caiu(namespace, vitima);
        return switch (spec.getGolpe()) {
            case Processo -> {
                if (!jaCaiu) {
                    // O sinal 9 não dá tempo de despedida, como uma máquina que perde a
                    // energia. O -1 atinge todos os processos, menos o primeiro, que nos
                    // contêineres daqui é só quem vigia os outros.
                    executar(namespace, vitima.pod(), "kill -9 -1", Duration.ofSeconds(3));
                }
                yield jaCaiu || esperarQueda(namespace, vitima) ? Desfecho.Acertou : Desfecho.Incerto;
            }
            case Pod -> {
                if (!jaCaiu) {
                    kubernetes.pods().inNamespace(namespace).withName(vitima.pod()).withGracePeriod(0).delete();
                }
                yield jaCaiu || esperarQueda(namespace, vitima) ? Desfecho.Acertou : Desfecho.Incerto;
            }
            case Pausa -> jaCaiu ? Desfecho.Perdeu : congelar(namespace, vitima, spec.getPausaSegundos());
        };
    }

    /**
     * O processo para no meio do que fazia, com conexões e travas abertas, e
     * depois continua como se nada tivesse acontecido. O shell que manda o
     * sinal não é atingido por ele, por isso consegue descongelar os outros.
     */
    private Desfecho congelar(String namespace, Vitima vitima, int segundos) throws InterruptedException {
        Optional<Integer> codigo = executar(namespace, vitima.pod(),
                "kill -STOP -1 && sleep " + segundos + " && kill -CONT -1", Duration.ofSeconds(segundos + 5L));
        return codigo.filter(c -> c == 0).isPresent() ? Desfecho.Acertou : Desfecho.Incerto;
    }

    private boolean esperarQueda(String namespace, Vitima vitima) throws InterruptedException {
        long limite = System.nanoTime() + ESPERA_PELA_QUEDA.toNanos();
        while (System.nanoTime() < limite) {
            if (caiu(namespace, vitima)) {
                return true;
            }
            Thread.sleep(200);
        }
        return false;
    }

    private boolean caiu(String namespace, Vitima vitima) {
        Pod pod = kubernetes.pods().inNamespace(namespace).withName(vitima.pod()).get();
        return pod == null || conteinerDePe(pod).filter(vitima.conteiner()::equals).isEmpty();
    }

    static Optional<String> conteinerDePe(Pod pod) {
        return pod.getStatus().getContainerStatuses().stream()
                .filter(status -> status.getState() != null && status.getState().getRunning() != null)
                .map(ContainerStatus::getContainerID)
                .findFirst();
    }

    /** Vazio quando a sessão cai antes de responder, o normal para quem mata o próprio contêiner. */
    private Optional<Integer> executar(String namespace, String pod, String comando, Duration limite)
            throws InterruptedException {
        try (ExecWatch execucao = kubernetes.pods().inNamespace(namespace).withName(pod)
                .redirectingError()
                .exec("sh", "-c", comando)) {
            return Optional.ofNullable(execucao.exitCode().get(limite.toMillis(), TimeUnit.MILLISECONDS));
        } catch (ExecutionException | TimeoutException e) {
            return Optional.empty();
        }
    }
}
