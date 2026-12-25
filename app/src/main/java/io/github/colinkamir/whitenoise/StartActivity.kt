package io.github.colinkamir.whitenoise

import android.app.Activity
import android.os.Bundle

/** Starts the noise and closes at once. Used by the tile as a fallback. */
class StartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NoiseService.start(this)
        finish()
    }
}
