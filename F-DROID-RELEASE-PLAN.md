# F-Droid release plan

## Make the project public

- [x] License the code under Apache 2.0 and add a root `LICENSE` file.
- [ ] Verify and document redistribution rights for the launcher artwork and any other bundled assets.
- [ ] Review the Git history and publish only intended project files. Check `work/` for local test logs, screenshots, and alarm data snapshots.
- [ ] Publish the complete buildable source on a public Git host such as GitHub or GitLab. F-Droid has no GitHub popularity or verification requirement.
- [ ] Check the public development timeline against [F-Droid's inclusion policy](https://f-droid.org/docs/Inclusion_Policy/#quality-control). Plan for at least three months of active public development unless the app already has demonstrable users, you maintain other F-Droid apps, or the app was developed only for an event.

## Prepare the release

- [ ] Confirm that `com.minder.reminders` is the permanent, unique application ID.
- [ ] Decide whether F-Droid should sign the app or distribute a [reproducible build](https://f-droid.org/docs/Reproducible_Builds/) with your signature. Choose the reproducible route if you want installs from your own signed APKs to receive F-Droid updates without reinstalling.
- [ ] Document the release build requirements and run `./gradlew :app:assembleRelease` from a clean checkout using the configured Java 25 and Android SDK 37.
- [ ] Test the release on a physical phone, including locked-screen ringing, notification actions, and reboot recovery.
- [ ] Add listing metadata under `fastlane/metadata/android/en-US/` with short and full descriptions, an icon, phone screenshots, and `changelogs/1.txt`. Highlight the swipeable alarm cards and monthly and yearly schedules.
- [ ] Confirm `versionName = "0.1.1"` and `versionCode = 2`, then tag and push the release as `v0.1.1`.

## Submit to F-Droid

- [ ] Add `metadata/com.minder.reminders.yml` to a fork of [fdroiddata](https://gitlab.com/fdroid/fdroiddata). Point it to the public source and release tag, declare the license, and configure tag-based update checks.
- [ ] Validate the recipe with F-Droid lint and a test build using the [submission guide](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/). Verify that F-Droid's build environment can use the configured toolchain.
- [ ] Open a merge request in `fdroiddata`, or file a [Request for Packaging](https://gitlab.com/fdroid/rfp/-/issues) if you want help preparing the recipe.
- [ ] Respond to maintainer feedback and address any build or policy issues. Listing in the official catalog requires F-Droid to accept the submission.
- [ ] After publication, check the listing and install the F-Droid build. For future releases, increment `versionCode`, add the matching changelog, and push a new release tag.
