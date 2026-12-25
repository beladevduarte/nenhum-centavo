package nenhumcentavo.banco;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class Erros {

    private static final Logger log = LoggerFactory.getLogger(Erros.class);

    @ExceptionHandler
    ProblemDetail recusada(Recusa recusa) {
        return ProblemDetail.forStatusAndDetail(recusa.status(), recusa.getMessage());
    }

    /**
     * O PostgreSQL recusou os valores e desfez tudo. Repetir daria no mesmo,
     * então não pode ser 503.
     */
    @ExceptionHandler
    ProblemDetail valoresInvalidos(DataIntegrityViolationException erro) {
        log.warn("Pedido recusado pelo banco de dados: {}", erro.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                "Os valores do pedido não podem ser gravados.");
    }

    /**
     * Se a conexão cair durante o commit, nem o servidor sabe se gravou.
     * O 503 diz isso ao cliente, que repete o pedido com a mesma chave.
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail bancoForaDoAr(Exception erro) {
        log.warn("Banco de dados indisponível: {}", erro.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Resultado desconhecido. Repita com a mesma chave.");
    }
}
