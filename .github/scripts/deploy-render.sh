#!/usr/bin/env bash
# Deploys COMMIT of this public repository to Render and waits until it is live: deploy-render.sh COMMIT
# The first run creates the web service in the project. Later runs update its settings and deploy to it.
set -euo pipefail

commit="$1"
name="${RENDER_SERVICE_NAME:-watchtogether}"
api="${RENDER_API_URL:-https://api.render.com/v1}"
poll="${POLL_SECONDS:-10}"

for variable in RENDER_API_KEY RENDER_PROJECT_ID DATABASE_URL DATABASE_USER DATABASE_PASSWORD; do
  if [[ -z "${!variable:-}" ]]; then
    echo "::error::$variable is not set. See 'Deploy' in README.md."
    exit 1
  fi
done

# render METHOD PATH [JSON]. The key and the JSON, which has passwords, stay out of the process list.
render() {
  local response status
  response=$(curl -sS --max-time 60 --write-out '\n%{http_code}' --request "$1" "$api$2" \
    --header @<(printf 'Authorization: Bearer %s\nAccept: application/json\nContent-Type: application/json\n' "$RENDER_API_KEY") \
    ${3:+--data @<(printf '%s' "$3")})
  status="${response##*$'\n'}"
  if [[ "$status" != 2* ]]; then
    echo "::error::Render answered $status to $1 $2: $(jq -r '.message? // empty' <<< "${response%$'\n'*}" 2> /dev/null)" >&2
    return 1
  fi
  printf '%s' "${response%$'\n'*}"
}

# The tables get their own schema, because Supabase offers the public one through its REST API.
# Supabase allows 15 connections, and during a deploy the old and the new version are both connected.
variables=$(jq -n '{
    DATABASE_URL: env.DATABASE_URL,
    DATABASE_USER: env.DATABASE_USER,
    DATABASE_PASSWORD: env.DATABASE_PASSWORD,
    SPRING_FLYWAY_DEFAULT_SCHEMA: "watchtogether",
    SPRING_DATASOURCE_HIKARI_SCHEMA: "watchtogether",
    SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: "5",
    SERVER_FORWARD_HEADERS_STRATEGY: "native",
    TMDB_API_KEY: env.TMDB_API_KEY
  } | with_entries(select(.value // "" != "")) | to_entries')

project=$(render GET "/projects/$RENDER_PROJECT_ID")
owner=$(jq -r '.owner.id' <<< "$project")
service=$(render GET "/services?name=$name&ownerId=$owner&type=web_service" |
  jq -c --arg name "$name" 'map(.service | select(.name == $name)) | first // empty')

if [[ -z "$service" ]]; then
  echo "Creating the service $name"
  created=$(render POST /services "$(jq --arg name "$name" --arg repo "https://github.com/$GITHUB_REPOSITORY" \
    --argjson project "$project" '{
      type: "web_service", name: $name, ownerId: $project.owner.id, environmentId: $project.environmentIds[0],
      repo: $repo, branch: "main", autoDeployTrigger: "off", envVars: map({key, value}),
      serviceDetails: {runtime: "docker", plan: "free", region: "frankfurt", healthCheckPath: "/actuator/health"}
    }' <<< "$variables")")
  service=$(jq -c .service <<< "$created")
  id=$(jq -r .id <<< "$service")
  deploy=$(jq -r .deployId <<< "$created")
else
  id=$(jq -r .id <<< "$service")
  while read -r variable; do
    render PUT "/services/$id/env-vars/$(jq -r .key <<< "$variable")" "$(jq -c '{value}' <<< "$variable")" > /dev/null
  done < <(jq -c '.[]' <<< "$variables")
  deploy=$(render POST "/services/$id/deploys" "$(jq -n --arg commit "$commit" '{commitId: $commit}')" | jq -r '.id // empty')
fi

if [[ -z "$deploy" ]]; then # Render has queued the deploy and did not say its id yet.
  sleep "$poll"
  deploy=$(render GET "/services/$id/deploys?limit=1" | jq -r '.[0].deploy.id')
fi

echo "Waiting for the deploy $deploy"
deadline=$((SECONDS + 1800))
while true; do
  # One failed request must not end the wait.
  status=$(render GET "/services/$id/deploys/$deploy" | jq -r .status) || status=unknown
  echo "$status"
  case "$status" in
    live) break ;;
    build_failed | update_failed | pre_deploy_failed | canceled | deactivated)
      echo "::error::The deploy ended with $status. Logs: $(jq -r .dashboardUrl <<< "$service")"
      exit 1 ;;
  esac
  if ((SECONDS >= deadline)); then
    echo "::error::The deploy was not live in time"
    exit 1
  fi
  sleep "$poll"
done

url=$(render GET "/services/$id" | jq -r .serviceDetails.url)
"$(dirname "$0")/wait-for-commit.sh" "$url" "$commit" 300
echo "Canlı ortam doğrulandı: $url" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
