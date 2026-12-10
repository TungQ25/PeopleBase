#!/bin/sh
set -eu
cd /workspace/backend

mvn() { /opt/maven-wrapper/mvnw -B -ntp "$@"; }
snapshot() {
    find src/main -type f -exec sha256sum {} + | sort | sha256sum
}

app_pid=
watch_pid=
cleanup() {
    [ -z "$watch_pid" ] || kill "$watch_pid" 2>/dev/null || true
    [ -z "$app_pid" ] || kill "$app_pid" 2>/dev/null || true
}
trap cleanup EXIT
trap 'exit 0' INT TERM

# DevTools watches compiled classes, so compile explicitly after each source edit.
# target is a mounted volume: empty its contents, never remove the mountpoint.
# This also prevents stale classes when switching Git branches/checkouts.
find target -mindepth 1 -delete
mvn -Dmaven.test.skip=true compile
touch target/classes/.reloadtrigger
baseline=$(snapshot)
(
    previous=$baseline
    while sleep "${BACKEND_POLL_INTERVAL:-2}"; do
        current=$(snapshot)
        if [ "$current" != "$previous" ]; then
            previous=$current
            echo '[peoplebase-dev] Source changed; compiling...'
            if mvn -Dmaven.test.skip=true compile; then
                # Trigger only after all class/resource writes have completed.
                touch target/classes/.reloadtrigger
                echo '[peoplebase-dev] Compile complete; DevTools restart requested.'
            else
                echo '[peoplebase-dev] Compile failed; fix source to retry.' >&2
            fi
        fi
    done
) &
watch_pid=$!

jvm_args=
if [ "${BACKEND_DEBUG:-false}" = true ]; then
    jvm_args='-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005'
fi
mvn -Dmaven.test.skip=true spring-boot:run "-Dspring-boot.run.jvmArguments=$jvm_args" \
    '-Dspring-boot.run.arguments=--spring.devtools.restart.trigger-file=.reloadtrigger' &
app_pid=$!
wait "$app_pid"
