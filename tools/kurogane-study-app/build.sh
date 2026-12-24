#!/bin/bash
set -euo pipefail
tools=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$tools/../.." && pwd)
stage=$(cd "${1:?prepared Kurogane probe directory}" && pwd)
out=${2:?new build directory}
framework="$stage/engine/ios/build_ios/KuroganeShogi.xcframework"
test -d "$framework"
test -d "$root/app/iosApp/vendor/Firebase"
mkdir "$out"
cd "$out"
out=$PWD
git -C "$root" archive 8c2e9f4c5f61ae3a5b840ccc6ea7b10edaeb745a app | tar -xf -
patch -p1 -F 0 < "$tools/study.patch"
for source in app/analysis/src/commonMain/kotlin/dev/miyado/shogisupplement/blunder/KuroganeWinProb.kt \
              app/analysis/src/commonMain/kotlin/dev/miyado/shogisupplement/engine/KuroganeStudyOutput.kt \
              app/analysis/src/commonMain/kotlin/dev/miyado/shogisupplement/engine/StudyEngine.kt \
              app/ui/src/commonMain/kotlin/dev/miyado/shogisupplement/ui/report/StudyController.kt; do
    cp "$root/$source" "$source"
done
cp "$tools/KuroganeStudy.kt" app/ui/src/iosMain/kotlin/dev/miyado/shogisupplement/ui/
cp "$tools/KuroganeStudyHost.swift" app/iosApp/iosApp/
ln -s "$root/app/iosApp/vendor" app/iosApp/vendor
mkdir -p app/iosApp/iosAppUITests/Fixtures
cp -R "$stage/micro" "$framework" app/iosApp/
cd app/iosApp
xcodegen generate
xcodebuild -project iosApp.xcodeproj -scheme iosApp-Engineless \
  -configuration Debug-Engineless -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath "$out/DerivedData" \
  CODE_SIGN_IDENTITY=- CODE_SIGNING_ALLOWED=YES ARCHS=arm64 ONLY_ACTIVE_ARCH=YES build
