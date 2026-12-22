package nenhumcentavo.banco;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Quem pede escolhe a chave e repete a mesma chave ao tentar de novo.
 */
public record Pedido(
        @NotNull UUID chave,
        @NotNull Long origem,
        @NotNull Long destino,
        @NotNull @Positive Long centavos) {
}
