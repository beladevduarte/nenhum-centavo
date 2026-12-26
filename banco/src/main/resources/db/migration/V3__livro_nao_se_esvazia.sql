-- O truncate não passa pelos gatilhos de linha da V2.
create trigger lancamento_nao_se_esvazia before truncate on lancamento
    for each statement execute function livro_so_cresce();

create trigger transferencia_nao_se_esvazia before truncate on transferencia
    for each statement execute function livro_so_cresce();
