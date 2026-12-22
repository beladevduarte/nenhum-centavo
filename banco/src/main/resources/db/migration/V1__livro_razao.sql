create table conta (
    id            bigint generated always as identity primary key,
    titular       text   not null,
    saldo_inicial bigint not null check (saldo_inicial >= 0),
    saldo         bigint not null check (saldo >= 0)
);

create table transferencia (
    id        bigint generated always as identity primary key,
    chave     uuid        not null,
    modo      text        not null check (modo in ('SEGURO', 'INGENUO')),
    origem    bigint      not null references conta (id),
    destino   bigint      not null references conta (id),
    valor     bigint      not null check (valor > 0),
    criada_em timestamptz not null default now(),
    check (origem <> destino)
);

-- É este índice que impede a cobrança em dobro. O modo ingênuo fica de fora
-- de propósito: ele representa o sistema que esqueceu de criar a trava.
create unique index transferencia_chave_unica on transferencia (chave) where modo = 'SEGURO';
create index transferencia_chave on transferencia (chave);

create table lancamento (
    id            bigint generated always as identity primary key,
    transferencia bigint not null references transferencia (id),
    conta         bigint not null references conta (id),
    valor         bigint not null check (valor <> 0)
);

create index lancamento_conta on lancamento (conta);
create index lancamento_transferencia on lancamento (transferencia);
