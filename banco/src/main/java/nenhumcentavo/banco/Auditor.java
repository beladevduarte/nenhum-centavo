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
                    left join (select conta, sum(valor) as total from lancamento group by conta) l on l.conta = c.id
                    where c.saldo <> c.saldo_inicial + coalesce(l.total, 0)) as divergentes,
                  (select count(*) from (
                    select t.id from transferencia t left join lancamento l on l.transferencia = t.id
                    group by t.id
                    having count(l.id) <> 2
                      or count(*) filter (where l.conta = t.origem and l.valor = -t.valor) <> 1
                      or count(*) filter (where l.conta = t.destino and l.valor = t.valor) <> 1) torta) as tortas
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
