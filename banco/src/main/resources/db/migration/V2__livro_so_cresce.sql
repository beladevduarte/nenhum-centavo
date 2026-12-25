-- Livro-razão não se corrige apagando: um engano vira outro lançamento.
create function livro_so_cresce() returns trigger language plpgsql as $$
begin
    raise exception 'A tabela % só aceita inclusões', tg_table_name;
end
$$;

create trigger lancamento_so_cresce before update or delete on lancamento
    for each row execute function livro_so_cresce();

create trigger transferencia_so_cresce before update or delete on transferencia
    for each row execute function livro_so_cresce();
