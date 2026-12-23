# Status
## Done
- Core engines, 12 unit tests passing (simulated journeys on synthetic data).
## Written, never compiled or run
- Gradle setup, Room, JSON import, foreground service, AlarmManager backup, boot notice,
  notifications, alarm screen, onboarding, search, setup, active journey, data, history.
## Not built yet
Accelerometer use; Timetables/TrackSegments/AlarmConfiguration tables; scheduled times and
station brief; journey summary screen; favourites and recent searches; settings (sound,
vibration, thresholds); emergency contact and SMS; route animation; custom font; splash animation;
release signing; privacy policy; repository, UI and integration tests; multiple data packs.
## Known limitations
- After reboot, tracking must be resumed by tapping the notification (backup alarm is restored).
- Force-stop cancels everything.
- Default phone alarm sound is used; DND or zero volume can silence it.
- Without GPS the alarm sounds early.
