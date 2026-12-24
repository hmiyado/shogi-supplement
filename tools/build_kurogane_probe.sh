#!/bin/bash
set -euo pipefail

stage=$(cd "${1:?pass the prepared probe directory}" && pwd)
tools=$(cd "$(dirname "$0")" && pwd)
cd "$stage"
test -f profiles.json
test -f engine/cpp/usi_main.cpp
test ! -e engine/ios/build_ios
test ! -e kurogane_usi
xcrun --sdk macosx clang++ -std=c++17 -O2 -DKUROGANE_MICRO_ONLY -pthread \
  engine/cpp/usi_main.cpp -o kurogane_usi
(cd engine/ios && bash build_ios_xcframework.sh)
xc="$stage/engine/ios/build_ios/KuroganeShogi.xcframework"
for sdk in iphonesimulator iphoneos; do
  if [[ "$sdk" == iphonesimulator ]]; then
    target=arm64-apple-ios17.0-simulator
    lib="$xc/ios-arm64_x86_64-simulator"
  else
    target=arm64-apple-ios17.0
    lib="$xc/ios-arm64"
  fi
  xcrun --sdk "$sdk" swiftc -module-cache-path "$stage/cache" -parse-as-library \
    -target "$target" -I "$lib/Headers" "$tools/KuroganeStudyProbe.swift" \
    "$lib/libkurogane.a" -lc++ -o "$stage/$sdk-probe"
done
