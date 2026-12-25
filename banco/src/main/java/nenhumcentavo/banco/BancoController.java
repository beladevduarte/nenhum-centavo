package nenhumcentavo.banco;

import java.net.URI;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BancoController {

    /** Dez trilhões de reais. Deixa folga para somar todas as contas sem estourar. */
    private static final long SALDO_MAXIMO = 1_000_000_000_000_000L;

    record NovaConta(@NotBlank String titular, @NotNull @PositiveOrZero @Max(SALDO_MAXIMO) Long centavos) {
    }

    record Conta(long id, String titular, long centavos) {
    }

    private final JdbcClient jdbc;
    private final Transferidor transferidor;
    private final Auditor auditor;
    private final MeterRegistry metricas;

    BancoController(JdbcClient jdbc, Transferidor transferidor, Auditor auditor,
                    MeterRegistry metricas) {
        this.jdbc = jdbc;
        this.transferidor = transferidor;
        this.auditor = auditor;
        this.metricas = metricas;
    }

    @PostMapping("/contas")
    ResponseEntity<Conta> abrirConta(@Valid @RequestBody NovaConta nova) {
        long id = jdbc.sql("""
                insert into conta (titular, saldo_inicial, saldo)
                values (:titular, :centavos, :centavos) returning id
                """)
                .param("titular", nova.titular())
                .param("centavos", nova.centavos())
                .query(Long.class)
                .single();
        return ResponseEntity.created(URI.create("/contas/" + id))
                .body(new Conta(id, nova.titular(), nova.centavos()));
    }

    @GetMapping("/contas/{id}")
    ResponseEntity<Conta> verConta(@PathVariable long id) {
        return ResponseEntity.of(jdbc.sql("select id, titular, saldo from conta where id = :id")
                .param("id", id)
                .query((linha, n) -> new Conta(
                        linha.getLong("id"), linha.getString("titular"), linha.getLong("saldo")))
                .optional());
    }

    @PostMapping("/transferencias")
    ResponseEntity<Recibo> transferir(@Valid @RequestBody Pedido pedido) {
        Recibo recibo;
        try {
            recibo = transferidor.transferir(pedido);
        } catch (Recusa recusa) {
            contar("recusada");
            throw recusa;
        }
        contar(recibo.repetida() ? "repetida" : "nova");
        return ResponseEntity.status(recibo.repetida() ? HttpStatus.OK : HttpStatus.CREATED).body(recibo);
    }

    private void contar(String resultado) {
        metricas.counter("banco.transferencias", "resultado", resultado).increment();
    }

    @GetMapping("/transferencias/{chave}")
    ResponseEntity<Void> existe(@PathVariable UUID chave) {
        boolean existe = jdbc.sql("select exists (select 1 from transferencia where chave = :chave)")
                .param("chave", chave)
                .query(Boolean.class)
                .single();
        return existe ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/auditoria")
    Auditoria auditar() {
        return auditor.auditar();
    }
}
