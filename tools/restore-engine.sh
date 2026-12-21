#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../engine"
cat liblitertlm_jni.so.part{00,01,02,03} > liblitertlm_jni.so.tmp
printf "%s  %s\n" "1b2a020e948136e5560703ab85600d0b6bc39e34223f6c0fa6fb30d454316bd5" liblitertlm_jni.so.tmp | sha256sum -c -
mv liblitertlm_jni.so.tmp liblitertlm_jni.so
