# Nenhum Centavo

[![ci](https://github.com/beladevduarte/nenhum-centavo/actions/workflows/ci.yml/badge.svg)](https://github.com/beladevduarte/nenhum-centavo/actions/workflows/ci.yml)

O que acontece com o dinheiro quando o servidor morre no meio de uma transferência?

Este projeto responde na prática. Um banco em Java recebe transferências sem parar enquanto um operador Kubernetes, também em Java, derruba os servidores com `kill -9`. No fim, o operador confere duas coisas: se a soma de todas as contas continua a mesma e se tudo que o banco confirmou ao cliente está mesmo gravado.

## Resultado

| Experimento | Golpes | Transferências confirmadas | Maior espera de um cliente | Dinheiro sumido | Cobranças em dobro | Veredito |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| `kill -9` nos servidores | 8 | 40.443 | 7,3 s | R$ 0,00 | 0 | Aprovado |
| Pods apagados | 8 | 32.689 | 2,0 s | R$ 0,00 | 0 | Aprovado |
| `kill -9` no PostgreSQL | 3 | 52.308 | 31,4 s | R$ 0,00 | 0 | Aprovado |
| Servidores congelados por 6 s | 8 | 31.433 | 6,5 s | R$ 0,00 | 0 | Aprovado |
| Pods do próprio operador apagados | 5 | 135.828 | 0,8 s | R$ 0,00 | 0 | Aprovado |
| **Versão ingênua**, `kill -9` nos servidores | 8 | 35.857 | 4,3 s | **R$ 803,88** | **38** | **Reprovado** |

A maior espera conta do primeiro envio até a confirmação, com todas as tentativas no meio. É o preço da queda para quem está do outro lado: demora, mas ninguém fica sem resposta e nada some.

A última linha é o controle. É o mesmo programa, em um cluster igual, sob o mesmo ataque, só que com dois erros comuns: débito e crédito fora de uma transação, e chave do pedido gravada mas nunca consultada. Ele funciona enquanto nada quebra. Se um dia o controle passar no ataque, o CI falha, porque um teste que não acha o erro conhecido não prova nada sobre os outros.

Os seis experimentos rodam em clusters de verdade, criados com kind, a cada mudança na `main`. Os números variam a cada execução. Os da tabela são [desta aqui](https://github.com/beladevduarte/nenhum-centavo/actions/runs/51859659943).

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
    R[Operador reserva] -. assume se o líder cair .-> O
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
  golpe: Processo         # kill -9. Também há Pod (apaga) e Pausa (congela)
  duracaoSegundos: 90
  intervaloSegundos: 10
```

## Rodar na sua máquina

Precisa de Docker, [kind](https://kind.sigs.k8s.io) e kubectl, com uns 6 GB de memória livres para o Docker. No Windows, use o WSL.

```bash
scripts/laboratorio.sh subir               # cria o cluster e instala tudo
scripts/laboratorio.sh rodar 1-servidores  # roda um experimento
scripts/laboratorio.sh rodar               # roda os seis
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

**Servidor congelado não segura o dinheiro dos outros.** Um processo parado mantém a transação aberta e as contas travadas. Depois de três segundos assim, o PostgreSQL encerra a transação e solta as contas. Quando o servidor acorda, o commit dele falha, e o cliente já repetiu o pedido em outra réplica. ([`TransferidorSeguro`](banco/src/main/java/nenhumcentavo/banco/TransferidorSeguro.java))

**O livro-razão só cresce.** Gatilhos no PostgreSQL recusam alterar, apagar ou esvaziar os lançamentos, mesmo que o pedido venha do próprio banco. ([`V2`](banco/src/main/resources/db/migration/V2__livro_so_cresce.sql) e [`V3`](banco/src/main/resources/db/migration/V3__livro_nao_se_esvazia.sql))

**O status HTTP diz se vale a pena repetir.** 503 pede outra tentativa com a mesma chave. 4xx é definitivo. Trocar um pelo outro faria o cliente desistir de um pedido que pode ter sido executado, ou repetir para sempre um que nunca vai passar.

**O operador também pode morrer.** Há duas réplicas e só a líder trabalha. Antes de cada golpe ela anota a vítima no status do experimento. Quem retoma lê a anotação, vê se a vítima já caiu e não perde nem repete a conta. O experimento 6 é o operador apagando os próprios pods. ([`ExperimentoReconciler`](operador/src/main/java/nenhumcentavo/operador/ExperimentoReconciler.java))

**Permissão mínima.** O operador só alcança o próprio namespace. Os contêineres rodam sem root, sob o perfil `restricted` do Kubernetes, e só o banco fala com o PostgreSQL.

**Golpe só conta com prova.** O operador espera ver o contêiner trocar de identificador ou o pod sumir. No congelamento, a prova é o comando ter congelado e soltado os processos sem erro. ([`Agressor`](operador/src/main/java/nenhumcentavo/operador/Agressor.java))

**Os dois lados precisam contar a mesma história.** O operador compara o que o cliente viu com o que está gravado. Uma transferência confirmada que não existe reprova, e uma gravada sem o cliente saber também. ([`Juiz`](operador/src/main/java/nenhumcentavo/operador/Juiz.java))

**Cada experimento responde só por si.** O livro guarda tudo que já passou por ele. O operador audita antes da carga e julga só o que mudou, para um rombo antigo não reprovar o experimento seguinte. ([`ExperimentoReconciler`](operador/src/main/java/nenhumcentavo/operador/ExperimentoReconciler.java))

**Sem golpe, sem aprovação.** Se nada foi derrubado ou nenhuma transferência passou, o veredito é `Inconclusivo`. ([`Juiz`](operador/src/main/java/nenhumcentavo/operador/Juiz.java))

## Limites

- O PostgreSQL tem uma instância só. O experimento 3 mostra que ele se recupera de um `kill -9`, mas ninguém transfere enquanto ele volta. Também não cobre perda de disco nem troca para uma réplica.
- Não há simulação de rede lenta ou partida ao meio.
- Passar no ataque é evidência, não prova formal: um defeito raro pode não aparecer em um minuto e meio.
- O banco usa no PostgreSQL o mesmo usuário que cria as tabelas. Em produção seriam dois, e o da aplicação não poderia desligar o gatilho do livro-razão.
- Um experimento dura no máximo 15 minutos, porque a carga guarda na memória tudo que foi confirmado para conferir no fim.
- É um laboratório. A API não tem autenticação e a senha do banco está no repositório de propósito, para um cluster que só existe na máquina de quem roda.

## Testes

`mvn verify`, com Java 25 e Docker ligado. Os testes do banco usam um PostgreSQL real via Testcontainers e incluem a mesma chave enviada trinta vezes em paralelo, centenas de transferências cruzadas entre duas contas e um servidor que congela antes do commit. Os do operador criam um operador novo a cada passo, como se o anterior tivesse morrido.

O CI também analisa o código com CodeQL e procura falhas conhecidas nas três imagens. Imagens de base e actions são fixadas pelo hash, e o Dependabot propõe as atualizações.

## Acompanhar

O banco publica métricas para o Prometheus na porta 8081, separada da API, e registra os logs em JSON no formato ECS:

```bash
kubectl -n nenhum-centavo port-forward deployment/banco 8081
curl -s localhost:8081/actuator/prometheus | grep banco_transferencias
```

## Licença

Todos os direitos reservados. O código está público para leitura e avaliação; para reutilizar, peça autorização. Veja o arquivo [LICENSE](LICENSE).
