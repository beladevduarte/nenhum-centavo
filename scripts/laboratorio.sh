#!/usr/bin/env bash
# Uso: scripts/laboratorio.sh subir | rodar [experimento...] | descer
set -euo pipefail
cd "$(dirname "$0")/.."

CLUSTER=nenhum-centavo
K="kubectl --context kind-$CLUSTER -n nenhum-centavo"

subir() {
  kind get clusters | grep -qx "$CLUSTER" || kind create cluster --name "$CLUSTER" --config k8s/kind.yaml --wait 120s
  local construcoes=()
  for modulo in banco carga operador; do
    docker build --build-arg MODULO="$modulo" -t "nenhum-centavo/$modulo:local" . &
    construcoes+=($!)
  done
  for pid in "${construcoes[@]}"; do wait "$pid"; done
  kind load docker-image --name "$CLUSTER" nenhum-centavo/{banco,carga,operador}:local
  # A CRD vai antes para já existir quando o operador começar.
  kubectl --context "kind-$CLUSTER" apply -f k8s/base/crd.yaml
  # O wait dá erro se perguntar antes de o status existir, por isso as tentativas.
  for tentativa in {1..10}; do
    kubectl --context "kind-$CLUSTER" wait --for=condition=Established --timeout=30s \
      crd/experimentos.beladevduarte.github.io && break
    [ "$tentativa" -lt 10 ] || return 1
    sleep 1
  done
  kubectl --context "kind-$CLUSTER" apply -k k8s/local
  $K rollout status statefulset/postgres --timeout=180s
  for d in banco banco-ingenuo operador; do
    $K rollout status "deployment/$d" --timeout=300s
  done
}

conferir() {
  local veredito esperado=Aprovado
  # Se o controle passar, o experimento não sabe achar erro e os outros não valem nada.
  if [ "$1" = 4-controle ]; then esperado=Reprovado; fi
  veredito=$($K get experimento "$1" -o jsonpath='{.status.veredito}')
  if [ "$veredito" != "$esperado" ]; then
    echo "$1: esperava $esperado, veio $veredito" >&2
    return 1
  fi
}

rodar() {
  local nomes=("$@") falhas=0
  if [ $# -eq 0 ]; then nomes=(1-servidores 2-pods 3-postgres 4-controle 5-congelados 6-operador); fi
  mkdir -p resultado
  # Um de cada vez: eles dividem o mesmo cluster e um atrapalharia o outro.
  for nome in "${nomes[@]}"; do
    $K delete experimento "$nome" --ignore-not-found --cascade=foreground
    $K apply -f "experimentos/$nome.yaml"
    $K wait --for=jsonpath='{.status.fase}'=Concluido "experimento/$nome" --timeout=450s
  done
  $K get experimentos -o json > resultado/experimentos.json
  $K get experimentos -o wide | tee resultado/experimentos.txt
  $K get pods -o wide | tee resultado/pods.txt

  for nome in "${nomes[@]}"; do
    conferir "$nome" || falhas=1
  done
  return $falhas
}

case "${1:-}" in
  subir) subir ;;
  rodar) shift; rodar "$@" ;;
  descer) kind delete cluster --name "$CLUSTER" ;;
  *) sed -n 2p "$0" >&2; exit 1 ;;
esac
