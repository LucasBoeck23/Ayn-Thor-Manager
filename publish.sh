#!/usr/bin/env bash
set -e

OUT="./publish"
PROJ="src/desktop/AynThorManager.Desktop/AynThorManager.Desktop.csproj"
APK="src/mobile/app/build/outputs/apk/release/app-release.apk"

rm -rf "$OUT" && mkdir -p "$OUT"
dotnet clean "$PROJ"

[ -f "src/mobile/gradlew" ] && (cd src/mobile && ./gradlew assembleRelease)
[ -f "$APK" ] && cp "$APK" "$OUT/Ayn Thor Manager.apk"

dotnet restore "$PROJ" -r win-x64
dotnet publish "$PROJ" --no-restore -c Release -r win-x64 -p:DebugType=None -p:DebugSymbols=false -o "$OUT"
rm -f "$OUT/thor-tv-sender.apk" "$OUT"/*.pdb

deb="$OUT/deb"
mkdir -p "$deb/DEBIAN" "$deb/usr/local/bin" "$deb/usr/share/applications"

dotnet restore "$PROJ" -r linux-x64
dotnet publish "$PROJ" --no-restore -c Release -r linux-x64 -p:DebugType=None -p:DebugSymbols=false -o "$deb/usr/local/bin"
mv "$deb/usr/local/bin/Ayn Thor Manager" "$deb/usr/local/bin/ayn-thor-manager"
rm -f "$deb/usr/local/bin/thor-tv-sender.apk" "$deb/usr/local/bin"/*.pdb

cat <<EOF > "$deb/DEBIAN/control"
Package: ayn-thor-manager
Version: 1.0.0
Architecture: amd64
Maintainer: Dev
Description: Ayn Thor Manager
EOF

cat <<EOF > "$deb/usr/share/applications/ayn-thor-manager.desktop"
[Desktop Entry]
Name=Ayn Thor Manager
Exec=/usr/local/bin/ayn-thor-manager
Icon=application-x-executable
Type=Application
Categories=Utility;
EOF

dpkg-deb --build "$deb" "$OUT/ayn-thor-manager_1.0.0_amd64.deb" >/dev/null
rm -rf "$deb"
