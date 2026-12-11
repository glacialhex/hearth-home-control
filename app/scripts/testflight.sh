#!/usr/bin/env bash
#
# Archive Hearth and upload it to App Store Connect for TestFlight.
#
#     app/scripts/testflight.sh             # archive, export, upload
#     app/scripts/testflight.sh --archive   # archive and export an .ipa only
#
# Signing is automatic on the team in project.yml; the archive registers the App ID
# and creates the distribution certificate and profile it needs. That needs Xcode
# signed in to an account on the team (Xcode → Settings → Accounts).
#
# The build number comes from the clock (YYYYMMDD.HHMM), so every upload is unique
# without anyone having to remember to bump it.

set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${TESTFLIGHT_OUT_DIR:-$APP_DIR/build}"
TEAM_ID="DCUSVD734A"
BUILD_NUMBER="$(date -u +%Y%m%d.%H%M)"

upload=1
case "${1:-}" in
  --archive) upload=0 ;;
  "") ;;
  *) echo "usage: $0 [--archive]" >&2; exit 64 ;;
esac

mkdir -p "$OUT_DIR"
archive="$OUT_DIR/Hearth-$BUILD_NUMBER.xcarchive"
options="$OUT_DIR/ExportOptions.plist"
destination=export
(( upload )) && destination=upload

cat > "$options" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>method</key><string>app-store-connect</string>
  <key>destination</key><string>$destination</string>
  <key>teamID</key><string>$TEAM_ID</string>
  <key>signingStyle</key><string>automatic</string>
  <key>uploadSymbols</key><true/>
  <key>manageAppVersionAndBuildNumber</key><false/>
  <key>testFlightInternalTestingOnly</key><false/>
</dict>
</plist>
PLIST

echo "==> xcodegen"
(cd "$APP_DIR" && xcodegen generate --spec project.yml --quiet)

echo "==> archive (build $BUILD_NUMBER)"
xcodebuild -project "$APP_DIR/Hearth.xcodeproj" -scheme Hearth -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$archive" \
  -allowProvisioningUpdates CURRENT_PROJECT_VERSION="$BUILD_NUMBER" archive | tail -n 3

echo "==> export ($destination)"
xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist "$options" \
  -exportPath "$OUT_DIR/export-$BUILD_NUMBER" -allowProvisioningUpdates | tail -n 5

echo "==> done: build $BUILD_NUMBER"
