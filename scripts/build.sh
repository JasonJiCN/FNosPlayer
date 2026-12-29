#!/usr/bin/env bash
# 构建飞牛播放器 debug APK。
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${JAVA_HOME:-}" ]; then
  for candidate in /opt/android-studio/jbr "$HOME/.jdks/jdk17" /usr/lib/jvm/java-17-openjdk-amd64; do
    if [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      break
    fi
  done
fi
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "未找到可用的 JDK（需要 JDK 17 或更高版本），请设置 JAVA_HOME" >&2
  exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

if [ -z "${ANDROID_HOME:-}" ]; then
  if [ -f local.properties ]; then
    sdk_dir="$(sed -n 's/^sdk.dir=//p' local.properties | head -1)"
    if [ -n "$sdk_dir" ] && [ -d "$sdk_dir" ]; then
      export ANDROID_HOME="$sdk_dir"
    fi
  fi
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Android/Sdk" ]; then
  export ANDROID_HOME="$HOME/Android/Sdk"
fi
if [ -z "${ANDROID_HOME:-}" ] || [ ! -d "$ANDROID_HOME" ]; then
  echo "未找到 Android SDK，请设置 ANDROID_HOME 或修改 local.properties 的 sdk.dir" >&2
  exit 1
fi

./gradlew --no-daemon :app:assembleDebug "$@"
echo
echo "APK: $(pwd)/app/build/outputs/apk/debug/app-debug.apk"
