#!/usr/bin/env bash
# Uso: scripts/laboratorio.sh subir | rodar | descer
set -euo pipefail
cd "$(dirname "$0")/.."

CLUSTER=nenhum-centavo
K="kubectl --context kind-$CLUSTER -n nenhum-centavo"

subir() {
  kind get clusters | grep -qx "$CLUSTER" || kind create cluster --name "$CLUSTER" --config k8s/kind.yaml --wait 120s
  for modulo in banco carga operador; do
    docker build --build-arg MODULO="$modulo" -t "nenhum-centavo/$modulo:local" .
    kind load docker-image --name "$CLUSTER" "nenhum-centavo/$modulo:local"
  done
  # A CRD vai antes para já existir quando o operador começar.
  kubectl --context "kind-$CLUSTER" apply -f k8s/base/crd.yaml
  kubectl --context "kind-$CLUSTER" wait --for=condition=Established crd/experimentos.beladevduarte.github.io
  kubectl --context "kind-$CLUSTER" apply -k k8s/local
  $K rollout status statefulset/postgres --timeout=180s
  for d in banco banco-ingenuo operador; do
    $K rollout status "deployment/$d" --timeout=300s
  done
}

conferir() { # nome, veredito esperado
  local veredito
  veredito=$($K get experimento "$1" -o jsonpath='{.status.veredito}')
  if [ "$veredito" != "$2" ]; then
    echo "$1: esperava $2, veio $veredito" >&2
    return 1
  fi
}

rodar() {
  mkdir -p resultado
  for arquivo in experimentos/*.yaml; do
    nome=$(basename "$arquivo" .yaml)
    $K delete experimento "$nome" --ignore-not-found --cascade=foreground
    $K apply -f "$arquivo"
    $K wait --for=jsonpath='{.status.fase}'=Concluido "experimento/$nome" --timeout=600s
  done
  $K get experimentos -o json > resultado/experimentos.json
  $K get experimentos -o wide | tee resultado/experimentos.txt
  $K get pods -o wide | tee resultado/pods.txt

  falhas=0
  for nome in 1-servidores 2-pods 3-postgres; do
    conferir "$nome" Aprovado || falhas=1
  done
  # Se o controle passar, o experimento não sabe achar erro e os outros não valem nada.
  conferir 4-controle Reprovado || falhas=1
  return $falhas
}

case "${1:-}" in
  subir) subir ;;
  rodar) rodar ;;
  descer) kind delete cluster --name "$CLUSTER" ;;
  *) sed -n 2p "$0" >&2; exit 1 ;;
esac
