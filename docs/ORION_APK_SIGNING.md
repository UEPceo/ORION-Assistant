# ORION APK signing and in-place updates

## CI debug APKs

The CI debug APK is signed with a stable **debug-only** PKCS#12 identity so consecutive APKs built by different GitHub-hosted runners keep the same signing certificate. This allows Android to install a newer CI debug APK over an earlier APK signed with this same identity, provided the application ID is unchanged and the version code increases.

The key is intentionally a development key, not a production secret. Never use this debug APK or certificate for Play Store distribution or production releases.

## Existing installations

Older CI APKs produced before stable signing was enabled may have been signed with a runner-generated debug key. Android does not permit an APK signed by a different certificate to update that installation. Such an installation needs a one-time replacement install; Android's normal app-data preservation cannot bypass signature verification.

After installing the stable-signed CI APK, subsequent stable-signed debug APKs can update in place.

An installation obtained from Google Play must be updated through Google Play (or a release APK signed with the matching Play upload/release key and accepted by the Play signing configuration). A debug APK cannot replace a Play-signed installation.

## Production signing

For release distribution, configure the four `ORION_RELEASE_STORE_FILE`, `ORION_RELEASE_STORE_PASSWORD`, `ORION_RELEASE_KEY_ALIAS`, and `ORION_RELEASE_KEY_PASSWORD` values in the protected CI environment. Keep the release keystore and credentials out of the repository.
