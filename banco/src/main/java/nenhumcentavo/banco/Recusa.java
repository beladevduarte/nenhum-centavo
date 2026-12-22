package nenhumcentavo.banco;

import org.springframework.http.HttpStatus;

/**
 * Resposta definitiva: repetir o mesmo pedido agora não muda o resultado.
 */
public class Recusa extends RuntimeException {

    private final HttpStatus status;

    private Recusa(HttpStatus status, String mensagem) {
        super(mensagem);
        this.status = status;
    }

    static Recusa saldoInsuficiente() {
        return new Recusa(HttpStatus.CONFLICT, "Saldo insuficiente");
    }

    static Recusa contaInexistente() {
        return new Recusa(HttpStatus.NOT_FOUND, "Conta inexistente");
    }

    static Recusa mesmaConta() {
        return new Recusa(HttpStatus.UNPROCESSABLE_CONTENT, "Origem e destino são a mesma conta");
    }

    static Recusa chaveReutilizada() {
        return new Recusa(HttpStatus.UNPROCESSABLE_CONTENT, "Chave já usada em outra transferência");
    }

    HttpStatus status() {
        return status;
    }
}
