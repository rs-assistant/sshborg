# SSH key and session protection

SSHBorg generates ECDSA P-256 signing keys in the Android Keystore and requires hardware enforcement of per-operation authentication. The app stores the public key and its local Keystore alias. It uses a fresh Android BiometricPrompt CryptoObject for each signature, with only Class 3 biometrics enabled. Android does not expose the successful modality, so the app requires a device-reported fingerprint or face feature and excludes devices that report an iris sensor. If a key is missing, invalidated, or lacks hardware enforcement, the connection fails. Protected identities are removed from JSch after authentication and are unavailable for SSH agent forwarding.

The app requires strong biometrics when opened and after screen lock or backgrounding. The lock hides the interface and cancels pending authorizations. Established sessions and transfers remain with their existing application services.

Android cloud backup and device transfer exclude app storage. The app's JSON backup contains host configuration and eligible preferences. It omits credentials and SSH key references. Legacy key rows remain visible for rotation, with legacy signing disabled. Generate a replacement on the device, install its public key on the server, reassign the host, then revoke the old public key and delete the legacy row.

## Verification

The build checks the debug and release backup policy. JVM tests check P-256 encoding, per-signature invocation, and rejection. An optional local-server test exercises real SSH jump authentication, a new SFTP transport, and signer cancellation using a test-only signer. Android instrumented tests cover the database migration, lock gate, session registration, and rejection of a hardware signing operation without biometric authorization.

A physical-device run should also confirm successful signing twice with separate biometric prompts, rejection of a PIN or password fallback, reauthentication after the screen is locked with a live SSH or SFTP session, and continuity of that session after unlock. Exercise both fingerprint and Class 3 face recognition where the device offers them.
