#!/bin/sh
set -eu
echo '@stage Installing Alpine dependencies'
/bin/sh /opt/alpine-online/apk-online --progress-fd 2 add nodejs npm git python3 curl
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
echo '@stage Downloading REA 7.2.0'
echo '@size 51118834'
curl -fL --progress-bar --retry 2 --connect-timeout 20 https://registry.npmjs.org/rea-agents/-/rea-agents-7.2.0.tgz -o rea.tgz
echo '@stage Verifying REA'
echo '708e6adcf84d1c886fa4ab58dedaa420371d7e8efd4b681c337c6dcf3924cf5618a84c9f93bbafbb6d2788b0aabccab24b811e974ddc11fc73837c63f0abb8a6  rea.tgz' | sha512sum -c -
echo '@stage Installing REA and npm dependencies'
npm install -g --prefer-offline --loglevel=http --no-audit --no-fund --engine-strict ./rea.tgz
rea --version
echo '@stage Checking the MCP connection'
node /opt/alpine-online/rea-bridge.cjs --check
