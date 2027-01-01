#!/usr/bin/env bash
set -euo pipefail

package=${1:?Expected the Chrome release ZIP}
version=$(unzip -p "$package" manifest.json | jq -er '.version')
if [[ "$version" != "${RELEASE_VERSION:?}" ]]; then
  echo "::error::Chrome manifest version $version differs from release $RELEASE_VERSION"
  exit 1
fi

item="publishers/${CWS_PUBLISHER_ID:?}/items/${CWS_EXTENSION_ID:?}"
api="https://chromewebstore.googleapis.com/v2/$item"
request() {
  local response
  if ! response=$(curl --silent --show-error --fail-with-body --max-time 120 \
      -H "Authorization: Bearer ${CWS_TOKEN:?}" "$@"); then
    jq -r '.error.message // "Chrome Web Store request failed"' <<< "$response" >&2
    return 1
  fi
  echo "$response"
}

# A rerun after a lost publish response must not replace a submission.
status=$(request --retry 3 "$api:fetchStatus")
if jq -e --arg version "$version" '
  [.publishedItemRevisionStatus, .submittedItemRevisionStatus][] |
  select(.state == "PUBLISHED" or .state == "PENDING_REVIEW" or .state == "STAGED") |
  .distributionChannels[]? | select(.crxVersion == $version)
' <<< "$status" >/dev/null; then
  echo "TwoFac $version has already been submitted."
  exit 0
fi
if [[ $(jq -r '.submittedItemRevisionStatus.state' <<< "$status") =~ ^(PENDING_REVIEW|STAGED)$ ]]; then
  echo "::error::Another version is pending review or staged. Resolve it before rerunning this job."
  exit 1
fi

upload=$(request -H 'Content-Type: application/zip' --data-binary "@$package" \
  "https://chromewebstore.googleapis.com/upload/v2/$item:upload")
state=$(jq -r '.uploadState' <<< "$upload")
if [[ "$state" == SUCCEEDED ]]; then
  jq -e --arg version "$version" '.crxVersion == $version' <<< "$upload" >/dev/null
fi
for attempt in {1..48}; do
  [[ "$state" == IN_PROGRESS ]] || break
  sleep 5
  status=$(request --retry 3 "$api:fetchStatus")
  state=$(jq -r '.lastAsyncUploadState' <<< "$status")
done
if [[ "$state" != SUCCEEDED ]]; then
  echo "::error::Chrome upload ended in state $state. Check the developer dashboard."
  exit 1
fi

result=$(request --json '{"publishType":"DEFAULT_PUBLISH"}' "$api:publish")
jq -r '.warningInfo.warnings[]? | .description' <<< "$result"
state=$(jq -r '.state' <<< "$result")
echo "TwoFac $version submission status: $state"
[[ "$state" == PENDING_REVIEW || "$state" == PUBLISHED ]]
