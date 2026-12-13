// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine

/**
 * Called with a photo's path just before the engine reads it (open, metadata, flip, sidecar load, image details). The app
 * sets it to make sure the file is really there: a photo of a network folder can be a placeholder until then.
 */
object RawAccess {
    @Volatile var prepare: (String) -> Unit = {}
}
