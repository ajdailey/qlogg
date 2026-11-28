#!/usr/bin/env bash
# Authenticode signing through Azure Artifact Signing, in a job with the
# signing environment and id-token: write.
#
#   sign.sh login    Downloads jsign into $RUNNER_TEMP, exchanges the job's
#                    OIDC token for an Azure access token and writes
#                    SIGNING_TOKEN, SIGNING_ENDPOINT, SIGNING_ALIAS and
#                    JSIGN_JAR to $GITHUB_ENV. Needs AZURE_TENANT_ID,
#                    AZURE_CLIENT_ID, SIGNING_ENDPOINT, SIGNING_ACCOUNT and
#                    SIGNING_PROFILE.
#   sign.sh <file>   Signs each file in place with an RFC 3161 timestamp; the
#                    certificate is short-lived, so a signature without one
#                    expires with it. dist.xml and makensis call this form.
set -euo pipefail

jsign_version=7.6
jsign_sha256=6cf58aa080e7ff82656f320cff8d4a3bff30408df8766806dcba3740dd839fa5

if [ "${1:-}" = login ]; then
  jar="$RUNNER_TEMP/jsign-$jsign_version.jar"
  curl -sSfL --retry 5 --retry-all-errors --retry-delay 10 -o "$jar" "https://repo1.maven.org/maven2/net/jsign/jsign/$jsign_version/jsign-$jsign_version.jar"
  echo "$jsign_sha256  $jar" | sha256sum -c -
  oidc=$(curl -sSf -H "Authorization: bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" \
    "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=api://AzureADTokenExchange" | jq -r .value)
  echo "::add-mask::$oidc"
  token=$(curl -sSf "https://login.microsoftonline.com/$AZURE_TENANT_ID/oauth2/v2.0/token" \
    --data-urlencode "client_id=$AZURE_CLIENT_ID" \
    --data-urlencode "scope=https://codesigning.azure.net/.default" \
    --data-urlencode "grant_type=client_credentials" \
    --data-urlencode "client_assertion_type=urn:ietf:params:oauth:client-assertion-type:jwt-bearer" \
    --data-urlencode "client_assertion=$oidc" | jq -r .access_token)
  if [ -z "$token" ] || [ "$token" = null ]; then
    echo "::error::No Azure access token"
    exit 1
  fi
  echo "::add-mask::$token"
  {
    echo "SIGNING_TOKEN=$token"
    echo "SIGNING_ENDPOINT=$SIGNING_ENDPOINT"
    echo "SIGNING_ALIAS=$SIGNING_ACCOUNT/$SIGNING_PROFILE"
    echo "JSIGN_JAR=$jar"
  } >> "$GITHUB_ENV"
  exit 0
fi

java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
for file in "$@"; do
  "$java" -jar "$JSIGN_JAR" --storetype TRUSTEDSIGNING --keystore "${SIGNING_ENDPOINT#https://}" \
    --storepass "$SIGNING_TOKEN" --alias "$SIGNING_ALIAS" \
    --tsaurl http://timestamp.acs.microsoft.com --tsmode RFC3161 "$file"
  echo "Signed $file"
done
