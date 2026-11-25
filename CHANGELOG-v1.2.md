# Okta lab pack v1.2 (23 Nov 2026), after the live API dry run

Dry run: shared org trial-9871328.okta.com (Identity Engine), prefix dry-, Super Admin API token, API/scripts only.
All 24 dry- objects removed with tools/cleanup-shared-org.mjs; nothing else was changed (the snapshots are in _work/dryrun).
v1.1 sources backed up in _work/src_backup_v1.1, and the old zip in _work/lab-code-v1.1.zip.

## Participant guide
- Lab 1.2: new step to create a {px}-Lab apps sign-in policy (Password, 1 factor) and assign it to your own apps. The org default "Any two factors"
  requires a phishing-resistant, device-bound factor, so password-only users like Sam couldn't sign in and /authorize never returned a code.
- Lab 1.3: costCenter is a base Okta user attribute ("Cost center"), so the Profile Editor/custom-attribute step is gone. SAML Test also gets {px}-Lab apps.
- Lab 0.3 naming table: adds {px}-Lab apps.
- Lab 4.1 step 13: the real error is consent_required, "You are not allowed any of the requested scopes."; without an admin role, GET /users returns [].
- Lab 6.1 step 5: E0000031 comes from a malformed filter; an unknown field returns no events.
- Lab 6.4 step 9: a duplicate login is reported as "exists"; the invalid email gives E0000001 with errorCauses.
- Lab 7.1: new step to assign {px}-Lab apps to {px}-Lab Mobile. Lab 7.4: Mobile 2 gets the group and the policy.
- Lab 8.1 step 6: filter on actor.alternateId eq "$MOBILE_CLIENT_ID" (the client is the actor).
- Lab 8.2 prereq: explains invalid_grant "denied by sign on policy" when no factor is enrolled.

## Trainer guide
- New "Live dry run results" table. The front matter, known limits, shared-org prep (costCenter, default app policy, 300/min users bucket),
  privileged-steps table, clean-up note and the solutions for 1.2, 1.3, 4.1, 6.1 and 7.4 are updated. The version is now 1.2.

## Code (lab-code.zip, same 35 files)
- day06-system-log/logs.mjs: LAB_PREFIX now also matches actor/target displayName, and the output shows the label and outcome.reason.
- day06-bulk-provisioning/bulk-provision.mjs: the error line now includes errorCauses.
- tools/cleanup-shared-org.mjs: header updated (verified live). README: test status updated.
