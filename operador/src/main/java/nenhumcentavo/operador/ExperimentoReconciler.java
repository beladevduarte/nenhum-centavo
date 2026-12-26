package nenhumcentavo.operador;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.Pod;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.Reconciler;
import io.javaoperatorsdk.operator.api.reconciler.UpdateControl;
import nenhumcentavo.operador.Agressor.Desfecho;
import nenhumcentavo.operador.Agressor.Vitima;
import nenhumcentavo.operador.Situacao.Fase;
import nenhumcentavo.operador.Situacao.Veredito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Preparando → Atacando → Conferindo → Concluido.
 *
 * Cada chamada dá no máximo um passo, grava onde parou e marca a próxima.
 *
 * O golpe usa dois passos: primeiro anota quem vai apanhar, depois bate. Se o
 * operador morrer entre um e outro, o próximo lê a anotação, vê se a vítima já
 * caiu e não perde nem repete a conta. É a mesma ideia da chave do pedido no
 * banco.
 */
class ExperimentoReconciler implements Reconciler<Experimento> {

    private static final Logger log = LoggerFactory.getLogger(ExperimentoReconciler.class);
    private static final Duration PRAZO_EXTRA = Duration.ofMinutes(5);

    private final Agressor agressor;
    private final TarefaDeCarga carga;
    private final Auditoria auditoria;
    private final Clock relogio;

    ExperimentoReconciler(Agressor agressor, TarefaDeCarga carga, Auditoria auditoria, Clock relogio) {
        this.agressor = agressor;
        this.carga = carga;
        this.auditoria = auditoria;
        this.relogio = relogio;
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

    private UpdateControl<Experimento> preparar(Experimento experimento, Situacao situacao)
            throws InterruptedException {
        // O início fica gravado antes de qualquer passo que possa falhar. Sem ele não há
        // prazo, e um Job que o Kubernetes recusa deixaria o experimento parado para sempre.
        if (situacao.getInicio() == null) {
            situacao.setFase(Fase.Preparando);
            situacao.setInicio(relogio.instant().toString());
            situacao.setGolpes(0);
            return UpdateControl.patchStatus(soStatus(experimento, situacao)).reschedule();
        }
        if (passouDoPrazo(experimento, situacao)) {
            return encerrar(experimento, situacao, Veredito.Inconclusivo, "O banco ou a carga não começou a tempo");
        }
        // Também gravado antes de criar a carga: depois dela, a foto já sairia com transferências novas.
        if (situacao.getAntes() == null) {
            Optional<Relatos.Banco> antes = auditoria.pedir(experimento.getSpec().getServico());
            if (antes.isEmpty()) {
                return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(1));
            }
            situacao.setAntes(antes.get());
            return UpdateControl.patchStatus(soStatus(experimento, situacao)).reschedule();
        }
        carga.criar(experimento);
        if (carga.pod(experimento).filter(TarefaDeCarga::comecou).isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(1));
        }
        log.info("{}: carga em andamento, começando o ataque", experimento.getMetadata().getName());
        situacao.setFase(Fase.Atacando);
        situacao.setInicio(relogio.instant().toString());
        return gravar(experimento, situacao, Duration.ofSeconds(experimento.getSpec().getIntervaloSegundos()));
    }

    private UpdateControl<Experimento> atacar(Experimento experimento, Situacao situacao)
            throws InterruptedException {
        Especificacao spec = experimento.getSpec();
        Duration intervalo = Duration.ofSeconds(spec.getIntervaloSegundos());
        Instant agora = relogio.instant();
        Instant inicio = Instant.parse(situacao.getInicio());

        if (passouDoPrazo(experimento, situacao)) {
            return encerrar(experimento, situacao, Veredito.Inconclusivo, "Não foi possível terminar o ataque");
        }
        if (situacao.getVitima() != null) {
            return bater(experimento, situacao);
        }
        if (agora.isAfter(inicio.plusSeconds(spec.getDuracaoSegundos()))) {
            situacao.setFase(Fase.Conferindo);
            return gravar(experimento, situacao, Duration.ofSeconds(1));
        }

        Instant anterior = situacao.getUltimoGolpe() == null ? inicio : Instant.parse(situacao.getUltimoGolpe());
        Duration falta = Duration.between(agora, anterior.plus(intervalo));
        if (falta.isPositive()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(falta);
        }

        Optional<Vitima> vitima = agressor.escolher(experimento.getMetadata().getNamespace(), spec.getAlvo());
        if (vitima.isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(1));
        }
        situacao.setVitima(vitima.get().pod());
        situacao.setVitimaConteiner(vitima.get().conteiner());
        situacao.setUltimoGolpe(agora.toString());
        return UpdateControl.patchStatus(soStatus(experimento, situacao)).reschedule();
    }

    private UpdateControl<Experimento> bater(Experimento experimento, Situacao situacao)
            throws InterruptedException {
        String nome = experimento.getMetadata().getName();
        Vitima vitima = new Vitima(situacao.getVitima(), situacao.getVitimaConteiner());
        Desfecho desfecho = agressor.golpear(
                experimento.getMetadata().getNamespace(), vitima, experimento.getSpec());
        if (desfecho == Desfecho.Incerto) {
            log.warn("{}: sem prova do golpe em {}, tentando de novo", nome, vitima.pod());
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(1));
        }
        if (desfecho == Desfecho.Acertou) {
            situacao.setGolpes(situacao.getGolpes() + 1);
            log.info("{}: golpe {} em {}", nome, situacao.getGolpes(), vitima.pod());
        }
        situacao.setVitima(null);
        situacao.setVitimaConteiner(null);
        return UpdateControl.patchStatus(soStatus(experimento, situacao)).reschedule();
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
        Optional<Relatos.Banco> banco = auditoria.pedir(experimento.getSpec().getServico())
                .map(depois -> depois.desde(situacao.getAntes()));
        if (banco.isEmpty()) {
            return UpdateControl.<Experimento>noUpdate().rescheduleAfter(Duration.ofSeconds(2));
        }

        situacao.setConfirmadas(cliente.get().confirmadas());
        situacao.setRecusadas(cliente.get().recusadas());
        situacao.setRetentativas(cliente.get().retentativas());
        situacao.setSemResposta(cliente.get().semResposta());
        situacao.setConfirmadasSumidas(cliente.get().confirmadasSumidas());
        situacao.setP99Milis(cliente.get().p99Milis());
        situacao.setMaiorEsperaMilis(cliente.get().maiorEsperaMilis());
        situacao.setCentavosSumidos(banco.get().centavosSumidos());
        situacao.setCobrancasEmDobro(banco.get().cobrancasEmDobro());
        Juiz.Sentenca sentenca = Juiz.julgar(situacao.getGolpes(), cliente.get(), banco.get());
        return encerrar(experimento, situacao, sentenca.veredito(), sentenca.motivo());
    }

    private boolean passouDoPrazo(Experimento experimento, Situacao situacao) {
        return relogio.instant().isAfter(Instant.parse(situacao.getInicio())
                .plusSeconds(experimento.getSpec().getDuracaoSegundos()).plus(PRAZO_EXTRA));
    }

    private UpdateControl<Experimento> encerrar(Experimento experimento, Situacao situacao,
                                                Veredito veredito, String motivo) {
        log.info("{}: {} ({})", experimento.getMetadata().getName(), veredito, motivo);
        situacao.setFase(Fase.Concluido);
        situacao.setVeredito(veredito);
        situacao.setMotivo(motivo);
        situacao.setVitima(null);
        situacao.setVitimaConteiner(null);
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
