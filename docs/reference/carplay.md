# CarPlay emulator reference

The debug emulator uses a real widescreen CarPlay home-screen screenshot from MacStories' iOS 26 review. It has the sidebar on the right and the app icon grid instead of an open app.

- Source page: https://www.macstories.net/stories/carplay-in-ios-26-the-macstories-review/
- Source image: https://cdn.macstories.net/img_4798-1758128732255.jpeg
- Downloaded with curl on 2026-10-09; original image is 1068×524 (2.038:1).
- Stored unchanged at `android/app/src/debug/assets/carplay-reference.jpg`.

The projection viewport is 1280×632 (2.025:1). `ProjectionPreviewView` scales the reference uniformly by height and clips approximately 4 output pixels from each horizontal edge. This fills the viewport without stretching glyphs/icons or adding side bars. The collapsed climate strip occupies the remaining 88 pixels of the 720p screen; expanding it temporarily overlays the projection.

The screenshot itself is static; launcher climate controls remain interactive. This is not a connected phone session. The image remains the property of its respective rights holders and is only a debug reference, excluded from release APKs. Android Auto retains the separate custom layout stand-in.

Regenerate the GIF and still PNG with:

```sh
python3 scripts/record-previews.py --only carplay
```
