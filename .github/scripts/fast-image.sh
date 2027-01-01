#!/usr/bin/env bash
# Builds and checks the image of Dockerfile.fast (W-971): fast-image.sh <image tag>. Everything it starts holds made-up data only.
set -euo pipefail
IMAGE=$1
WORK=target/fast
CHECK=.github/scripts/fast-image-check.py

docker network create fast
docker run -d --name fast-pg --network fast -p 127.0.0.1:5432:5432 -e POSTGRES_PASSWORD=made-up postgres:18
for _ in $(seq 60); do docker exec fast-pg psql -h 127.0.0.1 -U postgres -c 'select 1' >/dev/null 2>&1 && break; sleep 1; done
for db in build train app; do
  docker exec fast-pg psql -q -U postgres -c "CREATE DATABASE $db"
  docker exec fast-pg psql -q -U postgres -d "$db" -c 'CREATE SCHEMA wealthlens'
done

JWT_SECURITY_KEY=$(openssl rand -base64 48 | tr -d '\n')
PRIVACY_CONTACT="privacy-$(openssl rand -hex 8)@example.com"
DATABASE_PASSWORD=made-up
export JWT_SECURITY_KEY PRIVACY_CONTACT DATABASE_PASSWORD DATABASE_USERNAME=postgres
SETTINGS=(--network fast -p 127.0.0.1:8080:8080 -e JWT_SECURITY_KEY -e PRIVACY_CONTACT -e DATABASE_PASSWORD -e DATABASE_USERNAME)

# Spring Boot's own "native" profile prepares Spring's setup; no native image is made
DATABASE_URL=jdbc:postgresql://127.0.0.1:5432/build ./mvnw -B clean package -Pnative -DskipTests -Dcheckstyle.skip -Dspotless.check.skip=true
mkdir -p "$WORK"
cp target/wealthlens.jar "$WORK/"
cp .github/fast/java.options "$WORK/"

docker build --target training -t fast-training -f Dockerfile.fast "$WORK"
mkdir -m 777 "$WORK/out"
docker run -d --name fast-training "${SETTINGS[@]}" -e DATABASE_URL=jdbc:postgresql://fast-pg:5432/train -v "$PWD/$WORK/out:/out" fast-training
python3 "$CHECK" train fast-training train
docker stop --time 180 fast-training
sudo install -m 644 "$WORK/out/app.aot" "$WORK/app.aot"
docker rm fast-training

docker build -t "$IMAGE" -f Dockerfile.fast "$WORK"

# AOTMode=on: Java stops instead of starting slowly when it cannot use the cache
run() {
  docker rm -f fast-app >/dev/null 2>&1 || true
  docker run -d --name fast-app --memory=512m --memory-swap=512m "${SETTINGS[@]}" -e DATABASE_URL=jdbc:postgresql://fast-pg:5432/app -e JAVA_TOOL_OPTIONS=-XX:AOTMode=on "$@" "$IMAGE"
}
run -e APP_AUTH_REGISTRATION_OPEN=true
python3 "$CHECK" open fast-app app
run
python3 "$CHECK" closed fast-app app

# Nothing given while building may be kept in an image anyone can download
docker export fast-app -o "$WORK/image.tar"
mkdir "$WORK/image"
tar -xf "$WORK/image.tar" -C "$WORK/image" app.aot java.options run-app
(cd "$WORK/image/run-app" && for jar in *.jar; do mkdir "$jar.content" && (cd "$jar.content" && unzip -q "../$jar"); done)
for secret in "$JWT_SECURITY_KEY" "$PRIVACY_CONTACT" "fast-pg:5432" "127.0.0.1:5432/build"; do
  if grep -rqaF -- "$secret" "$WORK/image" || docker inspect "$IMAGE" | grep -qF -- "$secret"; then
    echo "::error::A value given while building is inside the image"
    exit 1
  fi
done
echo "The image is checked"
