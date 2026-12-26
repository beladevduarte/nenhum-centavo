package nenhumcentavo.operador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import org.junit.jupiter.api.Test;

class TarefaDeCargaTest {

    @Test
    void jobPertenceAoExperimentoEApontaParaOServico() {
        Experimento experimento = new Experimento();
        experimento.getMetadata().setName("teste");
        experimento.getMetadata().setNamespace("laboratorio");
        experimento.getMetadata().setUid("uid-1");
        Especificacao spec = new Especificacao();
        spec.setServico("banco");
        spec.setAlvo("banco");
        spec.setDuracaoSegundos(60);
        experimento.setSpec(spec);

        var job = new TarefaDeCarga(null, "carga:teste").montar(experimento);

        var dono = job.getMetadata().getOwnerReferences().getFirst();
        assertEquals("Experimento", dono.getKind());
        assertEquals("beladevduarte.github.io/v1", dono.getApiVersion());
        assertEquals("uid-1", dono.getUid());
        var variaveis = job.getSpec().getTemplate().getSpec().getContainers().getFirst().getEnv();
        assertTrue(variaveis.stream().anyMatch(v -> "http://banco:8080".equals(v.getValue())));
        assertTrue(variaveis.stream().anyMatch(v -> "75".equals(v.getValue())));
    }

    @Test
    void jobDeUmExperimentoApagadoNaoServeParaONovo() {
        Experimento antigo = new Experimento();
        antigo.getMetadata().setName("teste");
        antigo.getMetadata().setUid("uid-1");
        antigo.setSpec(new Especificacao());
        Experimento novo = new Experimento();
        novo.getMetadata().setName("teste");
        novo.getMetadata().setUid("uid-2");
        var job = new TarefaDeCarga(null, "carga:teste").montar(antigo);

        assertTrue(TarefaDeCarga.pertence(job, antigo));
        assertFalse(TarefaDeCarga.pertence(job, novo));
        assertFalse(TarefaDeCarga.pertence(null, novo));
    }

    @Test
    void leORelatoDaMensagemDeTermino() {
        var relato = TarefaDeCarga.relato(podTerminado(0,
                "{\"confirmadas\":10,\"recusadas\":1,\"semResposta\":0,\"retentativas\":4,\"confirmadasSumidas\":2,"
                + "\"p99Milis\":35,\"maiorEsperaMilis\":4100}"));

        assertEquals(new Relatos.Cliente(10, 1, 0, 4, 2, 35, 4100), relato.orElseThrow());
    }

    @Test
    void cargaQueFalhouNaoTemRelato() {
        assertTrue(TarefaDeCarga.relato(podTerminado(1, null)).isEmpty());
    }

    private static Pod podTerminado(int codigo, String mensagem) {
        return new PodBuilder().withNewStatus().addNewContainerStatus()
                .withNewState().withNewTerminated().withExitCode(codigo).withMessage(mensagem).endTerminated().endState()
                .endContainerStatus().endStatus().build();
    }
}
