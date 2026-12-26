package nenhumcentavo.operador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import io.fabric8.kubernetes.client.utils.Serialization;
import nenhumcentavo.operador.Agressor.Desfecho;
import nenhumcentavo.operador.Agressor.Vitima;
import nenhumcentavo.operador.Situacao.Fase;
import nenhumcentavo.operador.Situacao.Veredito;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Cada passo usa um operador novo, que só conhece o que ficou gravado no
 * status. É o pior caso: o operador morrendo depois de cada passo.
 */
class ExperimentoReconcilerTest {

    static final String RELATO = """
            {"confirmadas":10,"recusadas":0,"semResposta":0,"retentativas":3,"confirmadasSumidas":0,\
            "p99Milis":40,"maiorEsperaMilis":3100}""";

    final RelogioDeMao relogio = new RelogioDeMao();
    final AgressorFalso agressor = new AgressorFalso();
    final CargaFalsa carga = new CargaFalsa();
    /** O livro antes da carga e depois dela. */
    Optional<Relatos.Banco> antes = Optional.of(new Relatos.Banco(0, 0, 0, 0, 0, 0));
    Optional<Relatos.Banco> banco = Optional.of(new Relatos.Banco(10, 500, 500, 0, 0, 0));
    Experimento experimento;

    @BeforeEach
    void criarExperimento() {
        Especificacao spec = new Especificacao();
        spec.setServico("banco");
        spec.setAlvo("banco");
        spec.setDuracaoSegundos(30);
        spec.setIntervaloSegundos(10);
        experimento = new Experimento();
        experimento.getMetadata().setName("teste");
        experimento.getMetadata().setNamespace("laboratorio");
        experimento.setSpec(spec);
    }

    @Test
    void vaiAteOVeredito() throws Exception {
        passo();
        assertEquals(Fase.Preparando, status().getFase());
        passo();
        assertFalse(carga.criada, "a foto do livro precisa estar gravada antes da carga");
        passo();
        assertTrue(carga.criada);

        carga.pod = pod("Running", null);
        passo();
        assertEquals(Fase.Atacando, status().getFase());

        for (int golpe = 1; golpe <= 3; golpe++) {
            relogio.avancar(10);
            passo();
            passo();
            assertEquals(golpe, status().getGolpes());
        }
        relogio.avancar(1);
        passo();
        assertEquals(Fase.Conferindo, status().getFase());

        carga.pod = pod("Succeeded", RELATO);
        passo();
        assertEquals(Fase.Concluido, status().getFase());
        assertEquals(Veredito.Aprovado, status().getVeredito());
        assertEquals(3_100, status().getMaiorEsperaMilis());
    }

    @Test
    void anotaAVitimaAntesDeBater() throws Exception {
        comecarAtaque();

        passo();
        assertEquals("pod-1", status().getVitima());
        assertEquals(0, status().getGolpes());
        assertTrue(agressor.golpes.isEmpty());

        passo();
        assertNull(status().getVitima());
        assertEquals(1, status().getGolpes());
    }

    @Test
    void morrerDepoisDeBaterNaoPerdeNemRepeteAConta() throws Exception {
        comecarAtaque();
        passo();

        agressor.morreAoBater = true;
        assertThrows(IllegalStateException.class, this::passo);
        assertEquals("pod-1", status().getVitima());

        agressor.morreAoBater = false;
        passo();
        assertEquals(1, status().getGolpes());
        // A mesma vítima nas duas vezes: quem retoma não escolhe outra.
        assertEquals(List.of("pod-1", "pod-1"), agressor.golpes);
    }

    @Test
    void golpeSemProvaNaoContaEOPrazoEncerra() throws Exception {
        comecarAtaque();
        agressor.desfecho = Desfecho.Incerto;
        passo();
        passo();
        passo();
        assertEquals(0, status().getGolpes());
        assertEquals("pod-1", status().getVitima());

        relogio.avancar(600);
        passo();
        assertEquals(Veredito.Inconclusivo, status().getVeredito());
    }

    @Test
    void vitimaQueSumiuSozinhaNaoConta() throws Exception {
        comecarAtaque();
        agressor.desfecho = Desfecho.Perdeu;
        passo();
        passo();

        assertEquals(0, status().getGolpes());
        assertNull(status().getVitima());
    }

    @Test
    void naoBateAntesDoIntervalo() throws Exception {
        comecarAtaque();
        passo();
        passo();
        relogio.avancar(9);
        passo();

        assertNull(status().getVitima());
    }

    @Test
    void esperaOBancoVoltarParaAuditar() throws Exception {
        comecarAtaque();
        passo();
        passo();
        relogio.avancar(31);
        passo();
        carga.pod = pod("Succeeded", RELATO);
        var respostaBoa = banco;

        banco = Optional.empty();
        passo();
        assertEquals(Fase.Conferindo, status().getFase());

        banco = respostaBoa;
        passo();
        assertEquals(Veredito.Aprovado, status().getVeredito());
    }

    @Test
    void cargaQueFalhouEInconclusiva() throws Exception {
        comecarAtaque();
        relogio.avancar(31);
        passo();
        carga.pod = pod("Failed", null);
        passo();

        assertEquals(Veredito.Inconclusivo, status().getVeredito());
    }

    /** O livro é um só: o rombo de um experimento anterior não pode reprovar o seguinte. */
    @Test
    void julgaSoOQueMudouDuranteOExperimento() throws Exception {
        antes = Optional.of(new Relatos.Banco(50, 1_000, 900, 3, 2, 4));
        banco = Optional.of(new Relatos.Banco(60, 1_500, 1_400, 3, 2, 4));
        terminarAtaque();
        assertEquals(Veredito.Aprovado, status().getVeredito());
        assertEquals(0, status().getCentavosSumidos());
        assertEquals(0, status().getCobrancasEmDobro());
    }

    @Test
    void romboNovoReprovaMesmoComRomboAntigo() throws Exception {
        antes = Optional.of(new Relatos.Banco(50, 1_000, 900, 3, 2, 4));
        banco = Optional.of(new Relatos.Banco(60, 1_500, 1_399, 3, 2, 4));
        terminarAtaque();
        assertEquals(Veredito.Reprovado, status().getVeredito());
        assertEquals(1, status().getCentavosSumidos());
    }

    @Test
    void cargaQueOKubernetesRecusaTerminaComVeredito() throws Exception {
        passo();
        passo();
        carga.recusada = true;
        assertThrows(IllegalStateException.class, this::passo);

        relogio.avancar(600);
        passo();
        assertEquals(Veredito.Inconclusivo, status().getVeredito());
    }

    @Test
    void bancoForaDoArAntesDaCargaTerminaComVeredito() throws Exception {
        antes = Optional.empty();
        passo();
        passo();
        passo();
        assertFalse(carga.criada);

        relogio.avancar(600);
        passo();
        assertEquals(Veredito.Inconclusivo, status().getVeredito());
    }

    private void terminarAtaque() throws Exception {
        comecarAtaque();
        passo();
        passo();
        relogio.avancar(31);
        passo();
        carga.pod = pod("Succeeded", RELATO);
        passo();
    }

    private void comecarAtaque() throws Exception {
        carga.pod = pod("Running", null);
        passo();
        passo();
        passo();
        assertEquals(Fase.Atacando, status().getFase());
        relogio.avancar(10);
    }

    private void passo() throws InterruptedException {
        var auditoria = new Auditoria() {
            @Override
            Optional<Relatos.Banco> pedir(String servico) {
                return carga.criada ? banco : antes;
            }
        };
        // Ida e volta por JSON, como o status que passa pelo Kubernetes.
        Experimento lido = Serialization.unmarshal(Serialization.asJson(experimento), Experimento.class);
        var resposta = new ExperimentoReconciler(agressor, carga, auditoria, relogio).reconcile(lido, null);
        resposta.getResource().ifPresent(gravado -> experimento.setStatus(gravado.getStatus()));
    }

    private Situacao status() {
        return experimento.getStatus();
    }

    private static Pod pod(String fase, String mensagem) {
        var status = new PodBuilder().withNewStatus().withPhase(fase);
        return mensagem == null
                ? status.endStatus().build()
                : status.addNewContainerStatus().withNewState().withNewTerminated()
                        .withExitCode(0).withMessage(mensagem)
                        .endTerminated().endState().endContainerStatus().endStatus().build();
    }

    static class AgressorFalso extends Agressor {

        final List<String> golpes = new ArrayList<>();
        Desfecho desfecho = Desfecho.Acertou;
        boolean morreAoBater;
        int escolhas;

        AgressorFalso() {
            super(null);
        }

        @Override
        Optional<Vitima> escolher(String namespace, String alvo) {
            escolhas++;
            return Optional.of(new Vitima("pod-" + escolhas, "conteiner-" + escolhas));
        }

        @Override
        Desfecho golpear(String namespace, Vitima vitima, Especificacao spec) {
            golpes.add(vitima.pod());
            if (morreAoBater) {
                throw new IllegalStateException("o operador morreu aqui");
            }
            return desfecho;
        }
    }

    static class CargaFalsa extends TarefaDeCarga {

        Pod pod;
        boolean criada;
        boolean recusada;

        CargaFalsa() {
            super(null, "carga:teste");
        }

        @Override
        void criar(Experimento experimento) {
            if (recusada) {
                throw new IllegalStateException("o Kubernetes recusou o Job");
            }
            criada = true;
        }

        @Override
        Optional<Pod> pod(Experimento experimento) {
            return Optional.ofNullable(pod);
        }
    }

    static class RelogioDeMao extends Clock {

        private Instant agora = Instant.parse("2026-01-01T00:00:00Z");

        void avancar(long segundos) {
            agora = agora.plus(Duration.ofSeconds(segundos));
        }

        @Override
        public Instant instant() {
            return agora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }
}
