#!/usr/bin/env bash
# Rejoue les scénarios de la démonstration sur les quatre services démarrés (bash et curl suffisent).
#   bash scripts/demo.sh                                 affiche le résultat
#   bash scripts/demo.sh > docs/preuves/scenarios.md     remplace la preuve enregistrée
set -u
TOUR=${TOUR:-http://localhost:8080}; PAIEMENT=${PAIEMENT:-http://localhost:8081}
HOTEL=${HOTEL:-http://localhost:8082}; VOLS=${VOLS:-http://localhost:8083}
JSON='Content-Type: application/json'

for u in "$TOUR" "$PAIEMENT" "$HOTEL" "$VOLS"; do
  curl -s -f -o /dev/null "$u/health/ready" || { echo "Service non prêt : $u/health/ready" >&2; exit 1; }
done

champ() { sed -n "s/.*\"$1\":\"\{0,1\}\([^\",}]*\).*/\1/p" | head -1; }
JETON=$(curl -s -X POST "$TOUR/api/v1/auth/token" -H "$JSON" \
  -d "{\"utilisateur\":\"alice\",\"motDePasse\":\"${TOUR_MDP_ALICE:-demo-alice}\"}" | champ accessToken)
[ -n "$JETON" ] || { echo "Jeton non obtenu" >&2; exit 1; }
AUTH="Authorization: Bearer $JETON"

appel() { # méthode, chemin, corps, en-têtes...
  local m=$1 c=$2 d=$3; shift 3
  local h=(); for x in "$@"; do h+=(-H "$x"); done
  echo '```http'; echo "$m $c"; [ -n "$d" ] && echo "$d"
  if [ -n "$d" ]; then REPONSE=$(curl -s -w '\n%{http_code}' -X "$m" "$TOUR$c" -H "$AUTH" -H "$JSON" ${h[@]+"${h[@]}"} -d "$d")
  else REPONSE=$(curl -s -w '\n%{http_code}' -X "$m" "$TOUR$c" -H "$AUTH" ${h[@]+"${h[@]}"}); fi
  echo; echo "HTTP ${REPONSE##*$'\n'}"; echo "${REPONSE%$'\n'*}"; echo '```'
}
stocks() {
  local s c p
  s=$(curl -s "$VOLS/api/v1/vols/TU712" | champ nombreSiegesDisponibles)
  c=$(curl -s "$HOTEL/api/v1/chambres/2" | champ nombreDisponible)
  p=$(curl -s "$PAIEMENT/api/v1/comptes/CPT-0001" | champ solde)
  echo; echo "| Sièges TU712 | Chambres DOUBLE | Solde CPT-0001 |"; echo "|---|---|---|"; echo "| $s | $c | $p |"; echo
}
tour() { echo "{\"compte\":\"$1\",\"vol\":\"TU712\",\"nombreSieges\":$2,\"chambreId\":2,\"nombreChambres\":$3,\"nombrePersonnes\":$4}"; }

echo "# Scénarios exécutés"; echo
echo "Sortie de \`scripts/demo.sh\`, le $(date '+%d/%m/%Y à %H:%M')."
echo; echo "## 1. Devis : une réponse agrégée pour deux services"; echo
appel GET "/api/v1/devis?vol=TU712&sieges=2&chambreId=2&chambres=1&personnes=2" ""
echo; echo "## 2. Réservation confirmée"; echo; echo "Avant :"; stocks
CLE="demo-$(date +%s)-$$"
appel POST /api/v1/reservations "$(tour CPT-0001 2 1 2)" "Idempotency-Key: $CLE" "X-Correlation-Id: $CLE"
ID=$(echo "$REPONSE" | champ id)
echo; echo "Après :"; stocks
echo "## 3. Même demande renvoyée : aucune deuxième réservation"; echo
appel POST /api/v1/reservations "$(tour CPT-0001 2 1 2)" "Idempotency-Key: $CLE"
stocks
echo "## 4. Journal de la saga"; echo
appel GET "/api/v1/reservations/$ID/journal" ""
echo; echo "## 5. Annulation : compensation complète"; echo
appel POST "/api/v1/reservations/$ID/annuler" ""
stocks
echo "## 6. Refus métier"; echo; echo "Solde insuffisant :"; echo
appel POST /api/v1/reservations "$(tour CPT-0002 2 1 2)"
echo; echo "Trop de personnes pour une chambre double :"; echo
appel POST /api/v1/reservations "$(tour CPT-0001 3 1 3)"
stocks
echo "## 7. Accès sans jeton"; echo
AUTH="X-Sans-Jeton: 1"; appel GET /api/v1/reservations ""
echo; echo "## 8. Santé et métriques"; echo
appel GET /health/ready ""
echo; echo '```'; curl -s "$TOUR/metrics"; echo '```'
