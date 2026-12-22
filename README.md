# Nenhum Centavo

[![ci](https://github.com/beladevduarte/nenhum-centavo/actions/workflows/ci.yml/badge.svg)](https://github.com/beladevduarte/nenhum-centavo/actions/workflows/ci.yml)

O que acontece com o dinheiro quando o servidor morre no meio de uma transferência?

Este projeto responde na prática. Um banco em Java recebe transferências sem parar enquanto um operador Kubernetes, também em Java, derruba os servidores com `kill -9`. No fim, o operador confere duas coisas: se a soma de todas as contas continua a mesma e se tudo que o banco confirmou ao cliente está mesmo gravado.

## Resultado

| Experimento | Golpes | Transferências confirmadas | Dinheiro sumido | Cobranças em dobro | Veredito |
| --- | ---: | ---: | ---: | ---: | --- |
| `kill -9` nos servidores | 8 | 39.373 | R$ 0,00 | 0 | Aprovado |
| Pods apagados | 8 | 35.449 | R$ 0,00 | 0 | Aprovado |
| `kill -9` no PostgreSQL | 5 | 151.596 | R$ 0,00 | 0 | Aprovado |
| **Versão ingênua**, `kill -9` nos servidores | 8 | 56.221 | **R$ 1.070,24** | **41** | **Reprovado** |

A última linha é o controle. É o mesmo programa, em um cluster igual, sob o mesmo ataque, só que com dois erros comuns: débito e crédito fora de uma transação, e chave do pedido gravada mas nunca consultada. Ele funciona enquanto nada quebra. Se um dia o controle passar no ataque, o CI falha, porque um teste que não acha o erro conhecido não prova nada sobre os outros.

Os quatro experimentos rodam em clusters de verdade, criados com kind, a cada mudança na `main`. Os números variam a cada execução. Os da tabela são [desta aqui](https://github.com/beladevduarte/nenhum-centavo/actions/runs/51138625852).

## Como funciona

```mermaid
flowchart LR
    E[Experimento<br/>YAML] --> O[Operador]
    O -- cria --> C[Carga<br/>Job]
    O -- kill -9 --> B
    O -- kill -9 --> P
    C -- transferências --> B[Banco<br/>3 réplicas]
    B --> P[(PostgreSQL)]
    O -- auditoria --> B
    O -- veredito --> E
```

| Módulo | O que faz | Feito com |
| --- | --- | --- |
| [`banco`](banco) | Contas, transferências e livro-razão de partidas dobradas | Java 25, Spring Boot 4, PostgreSQL 17, Flyway |
| [`carga`](carga) | Simula os clientes e guarda tudo que foi confirmado | Java 25 puro, threads virtuais |
| [`operador`](operador) | Conduz o ataque, audita e dá o veredito | Java Operator SDK, Fabric8 |

Um experimento é um recurso do Kubernetes, como um Pod ou um Deployment:

```yaml
apiVersion: beladevduarte.github.io/v1
kind: Experimento
metadata:
  name: 1-servidores
spec:
  servico: banco          # quem recebe as transferências
  alvo: banco             # quem apanha
  golpe: Processo         # kill -9 no contêiner, ou Pod para apagar o pod
  duracaoSegundos: 90
  intervaloSegundos: 10
```

## Rodar na sua máquina

Precisa de Docker, [kind](https://kind.sigs.k8s.io) e kubectl, com uns 6 GB de memória livres para o Docker. No Windows, use o WSL.

```bash
scripts/laboratorio.sh subir               # cria o cluster e instala tudo
scripts/laboratorio.sh rodar 1-servidores  # roda um experimento
scripts/laboratorio.sh rodar               # roda os quatro
scripts/laboratorio.sh descer              # apaga o cluster
```

Para acompanhar enquanto acontece, em outro terminal:

```bash
kubectl -n nenhum-centavo get experimentos -w
```

## Decisões

**Quem pede escolhe a chave.** Quando a conexão cai, o cliente não sabe se a transferência aconteceu. Ele repete o pedido com a mesma chave até ter resposta. Um índice único no banco garante que a chave execute uma vez só, mesmo com duas réplicas recebendo o pedido no mesmo instante. ([`TransferidorSeguro`](banco/src/main/java/nenhumcentavo/banco/TransferidorSeguro.java))

**Uma transação só.** Débito, crédito, lançamentos e chave são gravados juntos ou não são gravados. Não há instante em que o dinheiro saiu de uma conta e não chegou na outra.

**Contas travadas sempre na mesma ordem.** Sem isso, uma transferência de A para B e outra de B para A poderiam travar uma à outra.

**503 quer dizer "não sei".** Se a conexão com o PostgreSQL cair durante o commit, nem o servidor sabe se gravou. A resposta diz isso, em vez de afirmar que falhou.

**`kill -9`, e não só apagar o pod.** Ao apagar um pod, o Kubernetes ainda avisa o processo e dá um instante para ele terminar. O sinal 9 não avisa. O experimento 2 apaga o pod mesmo assim, para exercitar a reposição. ([`Agressor`](operador/src/main/java/nenhumcentavo/operador/Agressor.java))

**O operador também pode morrer.** O andamento fica no status do experimento, dentro do cluster. Um operador novo lê o status e continua de onde o anterior parou. ([`ExperimentoReconciler`](operador/src/main/java/nenhumcentavo/operador/ExperimentoReconciler.java))

**Permissão mínima.** O operador só alcança o próprio namespace. Os contêineres rodam sem root, sob o perfil `restricted` do Kubernetes, e só o banco fala com o PostgreSQL.

**Sem golpe, sem aprovação.** Se nada foi derrubado ou nenhuma transferência passou, o veredito é `Inconclusivo`. ([`Juiz`](operador/src/main/java/nenhumcentavo/operador/Juiz.java))

## Limites

- O PostgreSQL tem uma instância só. O experimento 3 mata os processos dele e prova que ele se recupera, mas não cobre perda de disco nem troca para uma réplica.
- A retomada do operador depois de uma queda está no código, mas nenhum experimento derruba o operador ainda.
- Não há simulação de rede lenta ou partida ao meio.
- Passar no ataque é evidência, não prova formal: um defeito raro pode não aparecer em um minuto e meio.
- É um laboratório. A API não tem autenticação e a senha do banco está no repositório de propósito, para um cluster que só existe na máquina de quem roda.

## Testes

`mvn verify`, com Java 25 e Docker ligado. Os testes do banco usam um PostgreSQL real via Testcontainers e incluem a mesma chave enviada trinta vezes em paralelo e centenas de transferências cruzadas entre duas contas.

## Licença

[MIT](LICENSE)
