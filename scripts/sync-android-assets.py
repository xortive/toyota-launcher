"""Copy the shared icon and font assets into the native Android resource tree."""
from pathlib import Path
import shutil
root = Path(__file__).resolve().parents[1]
target = root / 'android/shared-res'
(target/'drawable').mkdir(parents=True, exist_ok=True)
(target/'font').mkdir(exist_ok=True)
# shared-res/drawable mirrors android/drawable, so deleted sources do not linger in builds.
for stale in (target/'drawable').glob('*.xml'):
    stale.unlink()
for file in (root/'android/drawable').glob('*.xml'):
    shutil.copyfile(file, target/'drawable'/file.name)
for source, dest in [('NotoSansJP-Light.ttf', 'noto_sans_jp_light.ttf'),
                     ('NotoSansJP-Bold.ttf', 'noto_sans_jp_bold.ttf'),
                     ('CrownMono-Light.ttf', 'crown_mono_light.ttf')]:
    shutil.copyfile(root/'assets/fonts'/source, target/'font'/dest)
print('Synced native drawables and fonts')
