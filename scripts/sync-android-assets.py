"""Copy the shared icons and fonts into the Android build through Gradle's syncSharedRes task.

Every Gradle build runs the same task before compiling, so this script is only needed
to refresh android/app/build/generated/shared-res without building. JAVA_HOME must point to a JDK (17 recommended).
"""
from pathlib import Path
import subprocess
root = Path(__file__).resolve().parents[1]
subprocess.run([str(root/'android/gradlew'), '-p', str(root/'android'), ':app:syncSharedRes'], check=True)
print('Synced native drawables and fonts')
