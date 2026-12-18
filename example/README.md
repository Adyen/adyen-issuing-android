# Issuing Example App

Start with **Sessions**, the default and recommended path for new integrations.
The runtime switch keeps the direct SDK available for comparison; a production app
normally uses one integration and does not need the switch.

See [PUBLIC_README.md](PUBLIC_README.md) for the provisioning and Card Reveal
walkthroughs, Google Wallet bounce provisioning demo, fake-backend limitations,
lifecycle guidance and build commands.

## Internal source checkout

This checkout uses SDK project dependencies rather than the published artifacts
used by the public example. Run:

```shell
./gradlew :example:testDebugUnitTest :example:assembleDebug :example:ktlintCheck
```

Also run `./gradlew :example:lintDebug`. The current Android lint implementation
crashes in `:provisioning:sessions:lintAnalyzeDebug` while analysing a Kotlin build
script (`findFirCompiledSymbol`). This is a tooling failure, not a passing lint
result; the checks above do not replace Android lint.
