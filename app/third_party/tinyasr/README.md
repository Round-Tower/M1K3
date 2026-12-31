# tinyasr, vendored

Speech recognition on the phone (ADR 0016). Apache-2.0, unchanged from
https://github.com/dkaraush/tinyasr at commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` (2026-12-29):
`src/`, `include/`, `Cargo.toml` and `LICENSE`. Upstream's `models/`, `web/` and README are left out
(the clone is over a gigabyte). The recogniser's files are downloaded by the app, never from here.

It has no crate dependencies. `app/tools/ear/build.sh` builds it, with `m1k3_ear.c`, into
`composeApp/src/androidMain/jniLibs/<abi>/libm1k3ear.so`, which are committed so that neither Gradle nor CI
needs Rust. Change anything here or in `m1k3_ear.c` and run that script again: `EarLibraryTest` fails until you do.
