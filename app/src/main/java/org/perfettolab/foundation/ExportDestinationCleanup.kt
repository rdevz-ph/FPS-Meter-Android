package org.perfettolab.foundation

/** A picker result is eligible only when its local provider and unique name are verified. */
internal fun isLocalExportProvider(authority: String?): Boolean =
    authority == "com.android.externalstorage.documents" ||
        authority == "com.android.providers.downloads.documents"

internal fun canRemoveExportDocument(authority: String?, displayName: String?, expected: String): Boolean =
    isLocalExportProvider(authority) && displayName == expected

internal enum class ExportCleanup(val detail: String) {
    REMOVED("Incomplete destination removed."),
    NOT_OPENED("The destination was never opened for writing. An empty document may remain."),
    PROVIDER("Cleanup unavailable for this document provider. An unverified file may remain."),
    NAME("The destination name could not be verified. An unverified file may remain."),
    IDENTITY("The destination file identity could not be verified. An unverified file may remain."),
    CHANGED("The destination changed before cleanup. An unverified file may remain."),
    REFUSED("The document provider refused or could not confirm removal. An unverified file may remain.")
}
