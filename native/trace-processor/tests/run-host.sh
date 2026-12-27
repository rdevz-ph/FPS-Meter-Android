#!/usr/bin/env bash
set -euo pipefail
source_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
output_dir="${1:?Pass a local scratch directory for the test executable}"
mkdir -p "$output_dir"
"${CXX:-g++}" -std=c++17 -Wall -Wextra -Werror -fsanitize=address,undefined \
    -fno-omit-frame-pointer -I "$source_dir/../perfettolab_jni" \
    "$source_dir/descriptor_reader_test.cc" -o "$output_dir/descriptor-reader-test"
UBSAN_OPTIONS=halt_on_error=1 "$output_dir/descriptor-reader-test"
printf 'Descriptor reader sanitizer checks passed\n'
