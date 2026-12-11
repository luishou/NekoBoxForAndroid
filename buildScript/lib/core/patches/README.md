# sing-box patches

`get_source.sh` applies every `*.patch` in this directory after checking out
`COMMIT_SING_BOX`. Patches must apply cleanly against that exact revision and
are skipped when already applied.

## reality-x25519mlkem768.patch

Stop removing the X25519MLKEM768 group from the REALITY ClientHello.

Xray-core >= 26.9.8 requires the hybrid post-quantum key share in REALITY
handshakes. The pinned sing-box revision strips it from both
`SupportedCurvesExtension` and `KeyShareExtension`, so the server treats the
connection as a normal visitor, forwards it to the fallback site, and the
client connects but cannot pass any traffic.

This matches upstream sing-box 1.14.5+, which removed the same filter.
Trade-off: in networks where DPI blocks hybrid ClientHellos, REALITY nodes may
need a classic-only fingerprint again.
