# Intrusion Activity & App Usage Logger Implementation Plan

Implements a comprehensive intrusion surveillance feature that records everything an unauthorized user does when the phone is accessed without consent (such as failed lock screen attempts, snatch triggers, or decoy mode bypasses), including apps visited, timestamps, and activity logs.

## User Review Required

> [!IMPORTANT]
> This feature leverages the existing `DecoyGuardService` (Accessibility Service) and `AntiSnatchAdminReceiver` to detect unauthorized access and automatically log foreground app transitions and user actions.

## Open Questions

- None. The architecture builds cleanly upon existing services and storage patterns in the app.

## Proposed Changes

### App Components

#### [NEW] [IntrusionLogger.kt](file:///C:/Users/ADMIN/ApkProjects/app-debug/app/src/main/java/com/example/comqydeantisnatch/ui/IntrusionLogger.kt)
- Manages intrusion recording state (`isIntrusionActive`).
- Appends visited apps, timestamps, and activity entries to local storage (`intrusion_activity_log.json`).
- Provides methods to retrieve logs, clear logs, and broadcast/sync logs via `AntiSnatchSender`.

#### [MODIFY] [DecoyGuardService.kt](file:///C:/Users/ADMIN/ApkProjects/app-debug/app/src/main/java/com/example/comqydeantisnatch/ui/DecoyGuardService.kt)
- When intrusion mode is active (or device is locked/snatched/duress), intercept and log every foreground package change (`AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED`) to `IntrusionLogger`.

#### [MODIFY] [AntiSnatchAdminReceiver.kt](file:///C:/Users/ADMIN/ApkProjects/app-debug/app/src/main/java/com/example/comqydeantisnatch/ui/AntiSnatchAdminReceiver.kt)
- On `ACTION_PASSWORD_FAILED`, activate intrusion logging and record the failed login event.

#### [MODIFY] [MainActivity.kt](file:///C:/Users/ADMIN/ApkProjects/app-debug/app/src/main/java/com/example/comqydeantisnatch/MainActivity.kt)
- Add an **Intrusion Activity & App Visit Log Card** in the UI to let the owner inspect what apps were visited and what activities took place during unauthorized access.

## Verification Plan

### Automated Tests
- Build verification via `gradle_build("app:assembleDebug")`.

### Manual Verification
- Test triggering intrusion logging and checking app visit entries in the UI.
