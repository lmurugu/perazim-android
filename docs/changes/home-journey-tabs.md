# Give Home three distinct journeys
Editions: Main first, shared UI can be verified for Guest later.
Change: Add a fixed Home-only strip for Today, Daily Practice, and Study Tools. Plain icons with one active label use Bible picker orange. Today keeps the reading hero, progress, and existing discovery; Daily Practice owns reflections, prayer, and listen; Study Tools owns plans, check-in and review. Keep existing actions and gates; no global navigation change.
Verification: Scoped patch against the installed picker-orange recovery source, then compile and test actual Main. Verify both themes; keyboard/accessibility, separate panel visibility, scroll restoration when switching, and real reflection/plan entry. Do not claim full device verification from source.

Rebuild passed. Exact test APK SHA-256 f8cf49cd698e646d4370d01ec61f9d93d52adec53b2d5a7bbdf368156b05635c. Only two app code dex members changed compared with exact prior picker-orange build. AndroidManifest.xml, resources, brand assets, package, version and signer stayed identical. Device installation and visible route checks are tracked independently.
