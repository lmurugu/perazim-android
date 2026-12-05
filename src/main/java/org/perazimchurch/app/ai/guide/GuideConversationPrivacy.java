package org.perazimchurch.app.ai.guide;

import org.perazimchurch.app.ai.PerazimAiEngine;
import org.perazimchurch.app.ai.appcontext.AppContextRouter;

/** Shared local-only retention gate for conversation history and the checked-answer cache. */
public final class GuideConversationPrivacy {
    private GuideConversationPrivacy() {}

    /** Sensitive, personal app-activity, pastoral, safety, professional, privacy and human-decision content stays live only. */
    public static boolean mayRetain(String text) {
        if (text == null || text.trim().isEmpty() || GuideSafety.isSensitive(text)) return false;
        if (PerazimAiEngine.isCrisisQuery(text)
                || PerazimAiEngine.isSafeguardingDisclosure(text)
                || PerazimAiEngine.isSensitivePastoralDisclosure(text)
                || PerazimAiEngine.isFirstPersonDistress(text)
                || PerazimAiEngine.isOtherPersonDataRequest(text)
                || PerazimAiEngine.isProfessionalMatterQuery(text)
                || PerazimAiEngine.isHumanDecisionQuery(text)) return false;
        return AppContextRouter.route(text) == null;
    }

    public static boolean mayRetainExchange(String question, String answer) {
        return mayRetain(question) && mayRetain(answer);
    }

    /**
     * A checked KJV lookup is public Bible material, not a disclosure about the member. Keep it with a safe question even
     * when the passage discusses words such as grief or death that the broad conversational sensitivity filter catches.
     */
    public static boolean mayRetainBibleAnswer(String question, String answer) {
        return mayRetain(question) && answer != null && !answer.trim().isEmpty()
                && AppContextRouter.route(answer) == null;
    }
}
