package nenhumcentavo.banco;

import java.util.UUID;

public record Recibo(UUID chave, long origem, long destino, long centavos, boolean repetida) {
}
