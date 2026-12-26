package nenhumcentavo.operador;

import java.util.Map;
import java.util.Optional;

import io.fabric8.kubernetes.api.model.ContainerStateTerminated;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.batch.v1.Job;
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.utils.Serialization;

/** O Job que faz as transferências enquanto o operador derruba coisas. */
class TarefaDeCarga {

    /** A carga começa antes do primeiro golpe e termina depois do último. */
    private static final int FOLGA_SEGUNDOS = 15;

    private final KubernetesClient kubernetes;
    private final String imagem;

    TarefaDeCarga(KubernetesClient kubernetes, String imagem) {
        this.kubernetes = kubernetes;
        this.imagem = imagem;
    }

    void criar(Experimento experimento) {
        String namespace = experimento.getMetadata().getNamespace();
        if (kubernetes.batch().v1().jobs().inNamespace(namespace).withName(nome(experimento)).get() == null) {
            kubernetes.resource(montar(experimento)).create();
        }
    }

    Optional<Pod> pod(Experimento experimento) {
        String namespace = experimento.getMetadata().getNamespace();
        Job job = kubernetes.batch().v1().jobs().inNamespace(namespace).withName(nome(experimento)).get();
        if (!pertence(job, experimento)) {
            return Optional.empty();
        }
        return kubernetes.pods().inNamespace(namespace)
                .withLabel("batch.kubernetes.io/controller-uid", job.getMetadata().getUid())
                .list().getItems().stream().findFirst();
    }

    /**
     * Quem apaga um experimento e cria outro com o mesmo nome pode encontrar o
     * Job antigo ainda de saída. O relato dele não vale para o experimento novo.
     */
    static boolean pertence(Job job, Experimento experimento) {
        return job != null && job.getMetadata().getOwnerReferences().stream()
                .anyMatch(dono -> dono.getUid().equals(experimento.getMetadata().getUid()));
    }

    static boolean comecou(Pod pod) {
        return !"Pending".equals(pod.getStatus().getPhase());
    }

    static boolean terminou(Pod pod) {
        return "Succeeded".equals(pod.getStatus().getPhase()) || "Failed".equals(pod.getStatus().getPhase());
    }

    /** O relato vem na mensagem de término do contêiner. Vazio se a carga falhou. */
    static Optional<Relatos.Cliente> relato(Pod pod) {
        return pod.getStatus().getContainerStatuses().stream()
                .map(status -> status.getState().getTerminated())
                .filter(fim -> fim != null && fim.getExitCode() == 0 && fim.getMessage() != null)
                .map(ContainerStateTerminated::getMessage)
                .map(json -> Serialization.unmarshal(json, Relatos.Cliente.class))
                .findFirst();
    }

    Job montar(Experimento experimento) {
        Especificacao spec = experimento.getSpec();
        return new JobBuilder()
                .withNewMetadata()
                    .withName(nome(experimento))
                    .withNamespace(experimento.getMetadata().getNamespace())
                    // Apagar o experimento apaga o Job junto.
                    .addNewOwnerReference()
                        .withApiVersion(experimento.getApiVersion())
                        .withKind(experimento.getKind())
                        .withName(experimento.getMetadata().getName())
                        .withUid(experimento.getMetadata().getUid())
                        .withController(true)
                    .endOwnerReference()
                .endMetadata()
                .withNewSpec()
                    .withBackoffLimit(0)
                    .withNewTemplate()
                        .withNewMetadata()
                            .addToLabels("app", "carga")
                        .endMetadata()
                        .withNewSpec()
                            .withRestartPolicy("Never")
                            .withAutomountServiceAccountToken(false)
                            .withNewSecurityContext()
                                .withRunAsNonRoot(true)
                                .withNewSeccompProfile().withType("RuntimeDefault").endSeccompProfile()
                            .endSecurityContext()
                            .addNewContainer()
                                .withName("carga")
                                .withImage(imagem)
                                .addNewEnv().withName("SERVICO")
                                    .withValue("http://" + spec.getServico() + ":8080").endEnv()
                                .addNewEnv().withName("DURACAO_SEGUNDOS")
                                    .withValue(String.valueOf(spec.getDuracaoSegundos() + FOLGA_SEGUNDOS)).endEnv()
                                .addNewEnv().withName("CLIENTES")
                                    .withValue(String.valueOf(spec.getClientes())).endEnv()
                                .withNewResources()
                                    .withRequests(Map.of("cpu", new Quantity("100m"), "memory", new Quantity("192Mi")))
                                    .withLimits(Map.of("memory", new Quantity("384Mi")))
                                .endResources()
                                .withNewSecurityContext()
                                    .withAllowPrivilegeEscalation(false)
                                    .withNewCapabilities().withDrop("ALL").endCapabilities()
                                .endSecurityContext()
                            .endContainer()
                        .endSpec()
                    .endTemplate()
                .endSpec()
                .build();
    }

    private static String nome(Experimento experimento) {
        return experimento.getMetadata().getName() + "-carga";
    }
}
