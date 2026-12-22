package nenhumcentavo.operador;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.utils.Serialization;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.Reconciler;
import io.javaoperatorsdk.operator.api.reconciler.UpdateControl;
import nenhumcentavo.operador.Situacao.Fase;
import nenhumcentavo.operador.Situacao.Veredito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Preparando → Atacando → Conferindo → Concluido.
 *
 * Cada chamada dá no máximo um passo, grava onde parou e marca a próxima.
 */
class ExperimentoReconciler implements Reconciler<Experimento> {

    private static final Logger log = LoggerFactory.getLogger(ExperimentoReconciler.class);
    private static final Duration PRAZO_EXTRA = Duration.ofMinutes(5);

    private final Agressor agressor;
    private final TarefaDeCarga carga;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    ExperimentoReconciler(Agressor agressor, TarefaDeCarga carga) {
        this.agressor = agressor;
        this.carga = carga;
    }

    @Override
    public UpdateControl<Experimento> reconcile(Experimento experimento, Context<Experimento> contexto)
            throws InterruptedException {
        Situacao situacao = Optional.ofNullable(experimento.getStatus()).orElseGet(Situacao::new);
        Fase fase = Optional.ofNullable(situacao.getFase()).orElse(Fase.Preparando);
        return switch (fase) {
            case Preparando -> preparar(experimento, situacao);
            case Atacando -> atacar(experimento, situacao);
            case Conferindo -> conferir(experimento, situacao);
            case Concluido -> UpdateControl.noUpdate();
        };
    }

    private UpdateControl<Experimento> preparar(Experimento experimento, Situacao situacao) {
        carga.criar(experimento);
        if (situacao.getInicio() == null) {
            situacao.setInicio(Instant.now().toString());
            situacao.setGolpes(0);
        }
        if (passouDoPrazo(experimento, situacao)) {
            return encerrar(experimento, situacao, Veredito.Inconclusivo, "A carga não começou a tempo");
        }
        if (carga.pod(experimento).filter(TarefaDeCarga::comecou).isEmpty()) {
            situacao.setFase(Fase.Preparando);
            return gravar(experimento, situacao, Duration.ofSeconds(1));
        }
        log.info("{}: carga em andamento, começando o ataque", experimento.getMetadata().getName());
        situacao.setFase(Fase.Atacando);
        situacao.setInicio(Instant.now().toString());
        return gravar(experimento, situacao, Duration.ofSeconds(experimento.getSpec().getIntervaloSegundos()));
    }

    private UpdateControl<Experimento> atacar(Experimento experimento, Situacao situacao) {
        Especificacao spec = experimento.getSpec();
        Duration intervalo = Duration.ofSeconds(spec.getIntervaloSegundos());
        Instant agora = Instant.now();
        Instant inicio = Instant.parse(situacao.getInicio());

        if (agora.isAfter(inicio.plusSeconds(spec.getDuracaoSegundos()))) {
            situacao.setFase(Fase.Conferindo);
            return gravar(experimento, situacao, Duration.ofSeconds(1));
        }

        Instant anterior = situacao.getUltimoGolpe() == null ? inicio : Instant.parse(situacao.getUltimoGolpe());
        Duration falta = Duration.between(agora, anterior.plus(intervalo));
        if (falta.isPositive()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(falta);
        }

        Optional<String> atingido = agressor.golpear(
                experimento.getMetadata().getNamespace(), spec.getAlvo(), spec.getGolpe());
        if (atingido.isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(1));
        }
        situacao.setGolpes(situacao.getGolpes() + 1);
        situacao.setUltimoGolpe(Instant.now().toString());
        log.info("{}: golpe {} em {}", experimento.getMetadata().getName(), situacao.getGolpes(), atingido.get());
        return gravar(experimento, situacao, intervalo);
    }

    private UpdateControl<Experimento> conferir(Experimento experimento, Situacao situacao)
            throws InterruptedException {
        if (passouDoPrazo(experimento, situacao)) {
            return encerrar(experimento, situacao, Veredito.Inconclusivo, "O banco ou a carga não terminou a tempo");
        }

        Optional<Pod> pod = carga.pod(experimento).filter(TarefaDeCarga::terminou);
        if (pod.isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(2));
        }
        Optional<Relatos.Cliente> cliente = pod.flatMap(TarefaDeCarga::relato);
        if (cliente.isEmpty()) {
            return encerrar(experimento, situacao, Veredito.Inconclusivo, "A carga falhou, veja o log do Job");
        }
        Optional<Relatos.Banco> banco = auditar(experimento.getSpec().getServico());
        if (banco.isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(2));
        }

        situacao.setConfirmadas(cliente.get().confirmadas());
        situacao.setRetentativas(cliente.get().retentativas());
        situacao.setSemResposta(cliente.get().semResposta());
        situacao.setConfirmadasSumidas(cliente.get().confirmadasSumidas());
        situacao.setCentavosSumidos(banco.get().centavosSumidos());
        situacao.setCobrancasEmDobro(banco.get().cobrancasEmDobro());
        Juiz.Sentenca sentenca = Juiz.julgar(situacao.getGolpes(), cliente.get(), banco.get());
        return encerrar(experimento, situacao, sentenca.veredito(), sentenca.motivo());
    }

    private Optional<Relatos.Banco> auditar(String servico) throws InterruptedException {
        HttpRequest pedido = HttpRequest.newBuilder(URI.create("http://" + servico + ":8080/auditoria"))
                .timeout(Duration.ofSeconds(30)).build();
        try {
            HttpResponse<String> resposta = http.send(pedido, BodyHandlers.ofString());
            return resposta.statusCode() == 200
                    ? Optional.of(Serialization.unmarshal(resposta.body(), Relatos.Banco.class))
                    : Optional.empty();
        } catch (IOException e) {
            log.info("Auditoria ainda indisponível em {}: {}", servico, e.toString());
            return Optional.empty();
        }
    }

    private static boolean passouDoPrazo(Experimento experimento, Situacao situacao) {
        return Instant.now().isAfter(Instant.parse(situacao.getInicio())
                .plusSeconds(experimento.getSpec().getDuracaoSegundos()).plus(PRAZO_EXTRA));
    }

    private UpdateControl<Experimento> encerrar(Experimento experimento, Situacao situacao,
                                                Veredito veredito, String motivo) {
        log.info("{}: {} ({})", experimento.getMetadata().getName(), veredito, motivo);
        situacao.setFase(Fase.Concluido);
        situacao.setVeredito(veredito);
        situacao.setMotivo(motivo);
        return UpdateControl.patchStatus(soStatus(experimento, situacao));
    }

    private static UpdateControl<Experimento> gravar(Experimento experimento, Situacao situacao, Duration proxima) {
        return UpdateControl.patchStatus(soStatus(experimento, situacao)).rescheduleAfter(proxima);
    }

    /** O server-side apply só aceita os campos que são nossos. */
    private static Experimento soStatus(Experimento experimento, Situacao situacao) {
        Experimento parcial = new Experimento();
        parcial.setMetadata(new ObjectMetaBuilder()
                .withName(experimento.getMetadata().getName())
                .withNamespace(experimento.getMetadata().getNamespace())
                .build());
        parcial.setSpec(null);
        parcial.setStatus(situacao);
        return parcial;
    }
}
