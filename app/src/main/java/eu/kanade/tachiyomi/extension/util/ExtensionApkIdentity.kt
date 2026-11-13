package eu.kanade.tachiyomi.extension.util

/** Keep identity and content-type checks independent of package-name prefixes. */
internal fun verifyExtensionApkIdentity(expectedPackage: String, actualPackage: String?, comic: Boolean) {
    check(actualPackage != null) { "Downloaded file is not a valid extension APK" }
    check(actualPackage == expectedPackage) { "Downloaded APK has a different package name" }
    check(comic) { "Downloaded APK is not a Comics extension" }
}
