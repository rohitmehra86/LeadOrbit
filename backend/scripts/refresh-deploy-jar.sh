#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -B -DskipTests package
mkdir -p deploy
cp -f target/leadorbit-0.1.0-SNAPSHOT.jar deploy/leadorbit.jar
echo "Updated deploy/leadorbit.jar ($(du -h deploy/leadorbit.jar | cut -f1))"
