# Main Home, Listen and Games follow-up; Guest Community device lock
Apply numbered visual patches against the recovered Main build-89 source recorded in PR #127, not the earlier GitHub default Android files. Apply in this order: compact Home, shared picker orange, Games discovery, Games accent token. The optional Guest policy test patch is separate and is not a Main UI change.

## Verified reference and design decisions
- The Bible book picker testament selection and selected translation both use the same selected card fill, #FF8A2B. This is not #E17D2F, the earlier Bible Search color, and not the yellow/peach accents. Reuse that bright orange for active actions, not a tinted page-wide background. Preserve visible labels where needed for meaning and a neutral inactive state.
- Apple's Kenya free iPhone games chart listed Roblox among the top entries at review time. Roblox's own support describes Continue Playing and mobile category browsing. Follow the useful structure, not its branding or network/infinite discovery: resume first, identifiable games next, one optional filter in All games.
- Offline multi-game collections such as No WiFi Games emphasize playable games even offline. Plato advertises dozens of recognizable games; no chat, monetization, or social expansion is implied by the comparison. Perazim keeps 14 actual local routes, saved progress and score access.
- Home's Today’s path stays; Daily practice and Study tools use compact Listen-like flat rows rather than stacked cards and icon backplates. Captions preserve purpose where a glyph alone cannot tell users what a route does.
- [Kenya iPhone game chart](https://apps.apple.com/ke/iphone/charts/6014?chart=top-free)
- [Roblox Continue Playing](https://en.help.roblox.com/hc/en-us/articles/21416941036564-Recommendations-Search-and-Ranking-on-Roblox)
- [Roblox mobile categories](https://en.help.roblox.com/hc/en-us/articles/203263460-Mobile-Searching-and-Browsing-For-Experiences)
- [No WiFi Games official listing](https://apps.apple.com/us/app/no-wifi-games-offline-games/id6468956525)
- [Plato official listing](https://apps.apple.com/us/app/plato-fun-multiplayer-games/id1054747306)

## Locked Community before showing member data
Connected Guest shares ordinary member routes with Main after server-confirmed sign-in, except no Assistant. Guest without membership is gated on Listen and Community. One optional device-auth step applies only to Community and routes that reveal its private contents. Success is not account sign-in; denial leaves the app in a guest-safe Community state without erasing the signed-in account. Device security can be turned off only after fresh proof. Data fetching/rendering and entry points must be gated, not just the tab. The staged pure contract passed its scenarios; the existing offline Guest has not been connected, device authentication has not been installed or tested, and this PR is not a release.
