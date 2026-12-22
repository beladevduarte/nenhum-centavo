package nenhumcentavo.operador;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.ExecWatch;
import io.fabric8.kubernetes.client.readiness.Readiness;
import nenhumcentavo.operador.Especificacao.Golpe;

/** Derruba um pod saudável escolhido por sorteio. */
class Agressor {

    private final KubernetesClient kubernetes;

    Agressor(KubernetesClient kubernetes) {
        this.kubernetes = kubernetes;
    }

    /** Devolve o nome do pod atingido, ou vazio se não havia nenhum de pé. */
    Optional<String> golpear(String namespace, String alvo, Golpe golpe) {
        List<Pod> saudaveis = kubernetes.pods().inNamespace(namespace).withLabel("app", alvo).list().getItems()
                .stream()
                .filter(pod -> pod.getMetadata().getDeletionTimestamp() == null)
                .filter(Readiness::isPodReady)
                .toList();
        if (saudaveis.isEmpty()) {
            return Optional.empty();
        }

        String nome = saudaveis.get(ThreadLocalRandom.current().nextInt(saudaveis.size())).getMetadata().getName();
        switch (golpe) {
            case Processo -> matarProcessos(namespace, nome);
            case Pod -> kubernetes.pods().inNamespace(namespace).withName(nome).withGracePeriod(0).delete();
        }
        return Optional.of(nome);
    }

    /**
     * Apagar o pod ainda dá um segundo de despedida, tempo de sobra para um
     * servidor educado terminar o que fazia. O sinal 9 não dá tempo nenhum,
     * como uma máquina que perde a energia. O -1 atinge todos os processos,
     * menos o primeiro, que nos dois contêineres é só quem vigia os outros.
     */
    private void matarProcessos(String namespace, String pod) {
        try (ExecWatch execucao = kubernetes.pods().inNamespace(namespace).withName(pod)
                .redirectingError()
                .exec("sh", "-c", "kill -9 -1")) {
            int codigo = execucao.exitCode().get(3, TimeUnit.SECONDS);
            // 137 é o próprio comando morrendo junto. Fora isso, o golpe não aconteceu
            // e não pode entrar na conta.
            if (codigo > 0 && codigo != 137) {
                throw new IllegalStateException("kill -9 falhou em " + pod + " com código " + codigo);
            }
        } catch (ExecutionException | TimeoutException e) {
            // Esperado: o contêiner morre junto com a sessão que mandou matá-lo.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
