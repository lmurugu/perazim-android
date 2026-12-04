package org.perazimchurch.app.ai.local;

/** Pure build-state wording so status decisions can be verified without Android or an emulator. */
public final class KnowledgeStatusText {
    private KnowledgeStatusText() {}

    public static String missingTrustedKey(String buildType) {
        if ("validation".equals(buildType)) return "Approved library + KJV (no signed package)";
        return "approved library and KJV only · no signed knowledge key in this build";
    }
}
