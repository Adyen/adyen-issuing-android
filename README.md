<picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/resources/adyen-issuing-android-hero-dark.svg">
    <img alt="Adyen Issuing Android SDKs — A suite of Android SDKs for the Adyen Issuing platform." src="docs/resources/adyen-issuing-android-hero-light.svg">
</picture>

[![License][shield.license.image]][shield.license.link]

# Adyen Issuing Android

This is the home page of the Adyen Issuing Android SDKs.

The repository contains the following SDKs:

- [Card Provisioning (Offline)][readme.provisioning.sdk]
- [Card Provisioning Sessions][readme.provisioning.sessions]
- [Adyen Card Reveal Sessions SDK][readme.card.reveal.sessions]
- [Adyen Card Reveal SDK][readme.card.reveal.sdk]

For integration guides, the Kotlin API reference, the migration guide, and a walkthrough of the example app, see the **[Adyen Issuing Android documentation site][docsite]**.

The repository also contains an [example app][readme.example.app] which demonstrates how to integrate the above SDKs into your banking Android app. 

## Environment Constraints

To ensure a high level of security for the sensitive operations performed by the Adyen Issuing SDKs, several runtime environment constraints are enforced. When integrating and testing the Adyen Issuing SDKs, please note that the following conditions will trigger defensive actions by the SDKs:

- **Debugging (Sessions SDKs)**: Debugger detection is tolerated only when the host app is marked `FLAG_DEBUGGABLE` and that session instance targets an allow-listed pre-production API host. The guard returns the existing `TamperError` if the session targets Live or an unknown/custom host (including a `SessionEnvironment.Debug(host)` endpoint that does not exactly match an allow-listed host), or if the app context or debuggability flags are unavailable, even in a debug build. Debugger detection covers a debuggable host app even with no debugger attached, so any debuggable build targeting Live returns `TamperError`; use Test for debugger-assisted sessions testing. A debugger attached to a non-debuggable app (for example on a userdebug or rooted device) returns `TamperError` in every environment. Signing a non-debuggable build with the Android debug certificate does not by itself trigger debugger detection. Other RASP detections are never tolerated.
- **Emulators & Virtual Environments**: The application is running on an emulator or within a virtual environment (a physical Android device is required for development and testing).
- **Rooted Devices**: The device has been rooted.
- **Hooking Frameworks**: A hooking or instrumentation framework is present.
- **Memory Scanning**: Tools are attempting to scan or manipulate the client application's memory.
- **Compromised Hardware**: The hardware integrity of the device is compromised.

These protections are in place to safeguard user data and prevent malicious interactions with the Adyen Issuing SDKs.

## Security Checklist

When integrating the Adyen Issuing Android SDKs into your banking application, it is essential to ensure that your client application is highly secure as it handles sensitive user data and performs critical operations. Please review the following sections in our [Security Guide](SECURITY.md) to ensure your integration meets modern security best practices:

- [1. Require User Authentication](SECURITY.md#1-require-user-authentication)
- [2. Prevent Screenshots and Screen Recording](SECURITY.md#2-prevent-screenshots-and-screen-recording)
- [3. Store Credentials Securely](SECURITY.md#3-store-credentials-securely)
- [4. Restrict Backup of Sensitive Data](SECURITY.md#4-restrict-backup-of-sensitive-data)
- [5. Handle Sensitive Data in Memory Carefully](SECURITY.md#5-handle-sensitive-data-in-memory-carefully)
- [6. Use Secure Networking](SECURITY.md#6-use-secure-networking)
- [7. Respond to Tamper Signals](SECURITY.md#7-respond-to-tamper-signals)
- [8. Prevent Tapjacking and Overlay Attacks](SECURITY.md#8-prevent-tapjacking-and-overlay-attacks)
- [9. Verify Release Builds Are Not Debuggable](SECURITY.md#9-verify-release-builds-are-not-debuggable)
- [10. Protect Exported Components](SECURITY.md#10-protect-exported-components)
- [11. Secure WebViews](SECURITY.md#11-secure-webviews)
- [12. ProGuard and R8 Configuration](SECURITY.md#12-proguard-and-r8-configuration)

## License

The SDKs are available under the Apache License, Version 2.0. For more information, see the [LICENSE][shield.license.link] file.<br>
The example app is available under the MIT license. For more information see the example app [LICENSE][license.example.app] file.

[shield.license.image]: https://img.shields.io/github/license/Adyen/adyen-issuing-android
[shield.license.link]: LICENSE
[readme.provisioning.sdk]: https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/provisioning-sdk/
[readme.provisioning.sessions]: https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/provisioning-sessions/
[readme.card.reveal.sessions]: https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/card-reveal/card-reveal-sessions/
[readme.card.reveal.sdk]: https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/card-reveal/card-reveal-sdk/
[readme.example.app]: example/PUBLIC_README.md
[license.example.app]: example/LICENSE
[docsite]: https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/
