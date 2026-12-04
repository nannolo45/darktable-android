// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplapi;

/**
 * Brief P9a-2 (PLAN.md 4.7): the LightPhotoLibrary app's side, registered with IDarktable.setAddon; darktable calls it.
 * Photos are named by their path relative to darktable's LPL work folder.
 */
interface ILplAddon {
    int apiVersion();

    /** The lighttable's delete: LplApi.REMOVED, UNSYNCED, OPEN_IN_DARKROOM or FAILED. */
    int remove(String raw, boolean evenUnsynced);

    oneway void syncNow(in List<String> raws);
    oneway void syncAll();
    oneway void stopIncoming();
    /** brief P8j item 3: batches that ended leave the module */
    oneway void dismissIncoming();
    oneway void showSettings();
    oneway void openInLpl(String raw);
    oneway void setAutoSync(boolean on);

    // ---- the darkroom's events
    oneway void opened(String raw, String next);
    oneway void left(String raw);
    oneway void edited(String raw);
    oneway void openResult(int requestId, boolean ok);

    // ---- versions (VersionHost) and export
    boolean canMakeVersion(String raw);
    /** VersionSync ordinal: 0 local, 1 waiting, 2 synced */
    int versionSync(String raw, int n);
    void versionMade(String raw, int n);
    /** 1 done, 0 not possible now, -1 not an LPL photo */
    int deleteVersion(String raw, int n);
    int cover(String raw);
    boolean canSetCover(String raw);
    /** an error text, or null when done */
    String setCover(String raw, int n);
    /** the file menu's sync line; null when not an LPL photo */
    String syncText(String raw);
    String syncOne(String raw);
    /** null = on offer; else the reason; "" = not listed */
    String exportOffer(String raw);
    /** [file]: relative path of the exported file in darktable's provider (exports/…); answers the result line */
    String sendExport(String raw, int version, String name, String file);
    /** "get from LightPhotoLibrary" for a LUT path: an error text or null */
    String fetchLut(String path);
    boolean lutOnServer(String path);
}
