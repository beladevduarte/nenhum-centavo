package nenhumcentavo.banco;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Refaz as contas a partir do livro-razão. É um comando só para que todos os
 * números venham da mesma fotografia do banco.
 */
@Service
class Auditor {

    private final JdbcClient jdbc;

    Auditor(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Auditoria auditar() {
        return jdbc.sql("""
                select
                  (select count(*) from transferencia) as transferencias,
                  (select coalesce(sum(saldo_inicial), 0) from conta) as esperados,
                  (select coalesce(sum(saldo), 0) from conta) as encontrados,
                  (select count(*) - count(distinct chave) from transferencia) as em_dobro,
                  (select count(*) from conta c
                    where c.saldo <> c.saldo_inicial
                      + (select coalesce(sum(l.valor), 0) from lancamento l where l.conta = c.id)) as divergentes,
                  (select count(*) from transferencia t
                    where not exists (
                      select 1 from lancamento l where l.transferencia = t.id
                      having count(*) = 2 and sum(l.valor) = 0 and max(l.valor) = t.valor)) as tortas
                """)
                .query((linha, n) -> new Auditoria(
                        linha.getLong("transferencias"),
                        linha.getLong("esperados"),
                        linha.getLong("encontrados"),
                        linha.getLong("em_dobro"),
                        linha.getLong("divergentes"),
                        linha.getLong("tortas")))
                .single();
    }
}
