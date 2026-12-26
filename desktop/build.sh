#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
cargo build --manifest-path engine/Cargo.toml --locked --release --target wasm32-unknown-unknown
node desktop/pack.cjs
