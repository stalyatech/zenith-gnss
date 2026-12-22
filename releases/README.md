# Release APKs

Signed with the Zenith release key (CN=Zenith, O=Stalyatech).
Certificate SHA-256: `01:01:9B:10:DF:97:4D:55:EA:12:CE:23:64:E9:E8:4B:92:D0:FC:3E:21:25:EC:AD:08:B3:56:2B:D4:08:89:23`

Check a download with `apksigner verify --print-certs Zenith-x.y.z.apk`.

Builds before 0.6.0 were signed with a debug key. Android will not update across a key change,
so uninstall the old app once before installing 0.6.0 or later.

| Version | File |
|---|---|
| 0.6.0 | [Zenith-0.6.0.apk](Zenith-0.6.0.apk) |
| 0.6.1 | [Zenith-0.6.1.apk](Zenith-0.6.1.apk) |
| 0.7.0 | [Zenith-0.7.0.apk](Zenith-0.7.0.apk) |
