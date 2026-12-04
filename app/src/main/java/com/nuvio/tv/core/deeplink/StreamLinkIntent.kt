package com.nuvio.tv.core.deeplink

import android.content.Intent
import android.net.Uri

internal fun browsableStreamIntent(url: String, applicationId: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .apply {
            // Recognized app links opened in the player belong to this installation.
            if (DeepLinkParser.parse(url) != null) setPackage(applicationId)
        }
