# ASI Installs (Android test app)
Read-only app and home screen widget for the install calendar. List, Week and Month views; tap a job for its Production and Install details.
GitHub builds it on every change to this folder (`.github/workflows/android.yml`) and puts the APK on the `android-test` release.
Each person enters their own monday API token; it is encrypted on the phone and sent only to monday. No job data or token is in this repository.
Test builds share one key kept in the Actions cache. If that cache is ever cleared, phones must uninstall before installing the next build. Move the key to a repository secret before giving the app to the team.
