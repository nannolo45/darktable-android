// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplapi;

import android.os.Bundle;
import app.dtandroid.lplapi.ILplAddon;

/**
 * Brief P9a-2 (PLAN.md 4.7): served by the darktable app (DarktableBridgeService), bound by the LightPhotoLibrary app.
 * Paths are relative to darktable's LPL work folder ("<server key>/<id>/<file>") and are read and written through
 * darktable's provider (LplApi.AUTHORITY); darktable owns the photo files. Every call needs the signature permission
 * LplApi.PERMISSION.
 */
interface IDarktable {
    /** LplApi.API_VERSION of darktable. */
    int apiVersion();

    /** The add-on registers its side (null: it unbinds); answers darktable's API version. */
    int setAddon(ILplAddon addon, int addonApiVersion);

    // ---- the editor callback (EditorPort)
    boolean isOpen(String raw);
    boolean darkroomOpen();
    int openVersion(String raw);
    boolean xmpReadOnly(String xmp);
    boolean writeIfOpen(String raw, String xmp);
    boolean reloadIfOpen(String raw, String xmp);
    /** The preview LightPhotoLibrary shows, written as JPEG to [target] (relative path); starts the engine when needed. */
    boolean renderPreview(String raw, String xmp, String target);

    // ---- shared styles, presets and layouts (SharedPort); bodies and keys as JSON text
    String sharedSnapshot();
    boolean sharedApply(String body);
    void sharedDelete(String key);
    String engineVersion();
    String versionText();

    // ---- events from the add-on
    oneway void photoArrived(String serverKey, long id);
    oneway void photoRemoved(String serverKey, long id);
    /** The lighttable's model (keys: LplApi.S_*). */
    oneway void status(in Bundle status);
    /** An `edit` / `open` job: open [raws] in the darkroom from [start]; answered with ILplAddon.openResult(requestId). */
    oneway void openRequest(int requestId, String title, in List<String> raws, int start, boolean edit);
}
