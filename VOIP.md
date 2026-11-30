# VoIP recordings (`.vop`): decoding, encoding and replacing custom voice clips (Toolkit-ATBR)

LBP's recorded voice clips (microphone recordings, recorded sackbot voices) are **VoIP
recordings**. This fork can decode them to WAV, encode audio into them, and swap one for
another in a mod.

**Quality stays game-limited.** Every clip is Speex narrowband: 8 kHz mono at about 15 kbit/s.
That's the format the game records and decodes, and importing better audio doesn't raise it.
The encoder can only match the game's own quality setting.

## What was already in the toolkit
* `ResourceType.VOIP_RECORDING`: magic `VOP`, type id 46, folder `audio/`, extension `.vop`. There was no class, decoder or encoder.
* `ActingData.VoIPRecording` (in `PNpc` sackbots, revision ≥ 0x33e): the recorded voice that a sackbot actor plays back.
* `PNpc.soundRecording*`: an inline recording buffer on sackbots. Not used by this tool.
* `PAudioWorld` (sound objects) uses named/GUID FMOD sounds, not VoIP clips.
* `cwlib.io.FMOD` reads FSB/FEV banks. That's the game's built-in sound, a separate system.
* `RLocalProfile.voipMutedPlayers` / `voipChatPaused` are chat settings, not clips.

## Format
A VoIP clip is a normal resource (`VOPb` header, revision, compression flags, zlib chunks, and an empty
dependency table) whose payload is a byte array:

```
varint  length              LEB128, bytes that follow
repeat (one packet per 20 ms):
  u8    flags               & 0x3F = Speex NB submode (sets the frame size)
                            & 0x80 = speech detected, & 0x40 = unknown
  u8[n] Speex NB frame      n = ceil(bits(submode) / 8); submode 5 = 300 bits = 38 bytes
```

* **Speex narrowband:** 8000 Hz, mono, 160 samples per frame, no Ogg wrapper.
* **Quality:** the game records at Speex quality 8 (submode 5, 15 kbit/s, 39 bytes per packet including the flags byte).
  * Submodes 6 and 7 (quality 9 and 10) are reported to crash the game, so the encoder stops at 8.
  * Wideband or ultra-wideband Speex isn't part of the format.
* **Where clips live:** they're user content. A level or plan references each clip by SHA1 hash, and the clip ships alongside it (in the level/plan's archive, a mod, or server uploads). They're not in gamedata.
* The format was reversed by gibbed. [uhwot/voiptool](https://github.com/uhwot/voiptool) (Rust, built on libspeex) is the public reference.
* This fork re-implements it in Java using JSpeex (`com.tianscar.javasound:javasound-speex`, Xiph BSD licence).
* Cross-checked against voiptool/libspeex both ways:
  * Java-encoded clips decode correctly in libspeex.
  * libspeex-encoded clips decode correctly in Java.
  * The two decoders give the same spectrogram and an envelope correlation of 0.99.

### Your sample (`093bf9….vop`, 6047 bytes)
* It's a **bare payload**: the `VOPb` resource header is missing (as with your earlier raw script payloads). The varint length (6045) matches the file exactly.
* 155 frames = **3.10 s**, all at submode 5 (quality 8). The speech flag is on all of them, and the unknown 0x40 flag is on 24.
* The content is two voiced phrases (about 0–1.0 s and 1.6–2.8 s) recorded very hot: peaks clip.
  * Decoded: `/workspace/out/voip/sample_decoded.wav`.
  * The libspeex reference decode is `/workspace/out/voip/sample_decoded_libspeex_reference.wav`.

## Using it
### GUI
* **Tools → VoIP Clip Converter...**:
  * pick a `.vop` (resource or bare payload) to decode it to WAV;
  * or pick an audio file to encode it as a full LBP3 resource or as a bare payload.
* On a VoIP entry in a mod or archive:
  * **Export → WAV** decodes it (8 kHz mono 16-bit).
  * **Replace → VoIP from audio (WAV/OGG/MP3...)** re-encodes an audio file in **the original clip's format**: the
    same container (full resource or bare payload), revision, compression flags and Speex quality (read from the
    submode its frames use). The audio is normalized to -1 dBFS.
  * In a mod, everything that speaks the clip is repointed: the hash reference and dependency entry, **and the
    speech script's `DialogueLengthMs`** (frames x 20 ms) in Magic Mouth plans and levels, then anything that
    referenced those by hash. Plans are checked afterwards (they must still parse, speak the new clip with the new
    length, and keep their mesh).

### CLI
```
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool info    clip.vop
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool decode  clip.vop out.wav
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool export  clip.vop out.wav            (same as decode)
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool export  in.mod [row] out.wav         (a clip in a mod)
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool encode  voice.wav new.vop [--like clip.vop] [--match-length]
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool wrap    bare.vop resource.vop   (or unwrap)
java -cp toolkit-atbr-linux-amd64.jar executables.VoipTool replace in.mod [row] voice.wav|ogg|mp3 -o out.mod [--normalize]
```

`replace` uses the same code as the GUI: the original's format (unless `--quality` is given), and what speaks the
clip is repointed with its `DialogueLengthMs` updated. `[row]` is a path, `g<guid>` or SHA1, optional when the mod
has one clip.

**Options:**
* `--quality 0-8`: default: `replace` keeps the original's, otherwise 8.
* `--complexity`: default 10.
* `--gain <dB>`, `--normalize`.
* `--format raw|resource`.
* `--revision`, `--branch`: default LBP3 0x21803f9, branch 0.

**Output format and length:**
* `--like clip.vop` copies the original's container. A bare original gives a bare output; a resource gives a resource with the same revision and flags.
* `--match-length` pads with silence or trims to the original's length. Frames are fixed-size, so the output is then **exactly the same number of bytes** as the original. That's handy for an in-place swap.

**Input audio:**
* WAV is read directly: 8/16/24/32-bit PCM or float, any rate, any channel count. It's mixed to mono and resampled to 8 kHz with an anti-aliasing filter.
* Other formats (mp3, ogg, flac, …) need `ffmpeg` on the PATH.

### Magic Mouth template
**File > New > From Template > Magic Mouth...** (or `NewModFromTemplate mouth <audio> -o out.mod`) builds a whole
Magic Mouth mod speaking your clip: the clip is encoded as here (quality 8, normalized by default), and the mouth's
plan is patched to point at it by hash (`VoIPResource`) with the new length (`DialogueLengthMs` = frames x 20 ms).
See [TEMPLATES.md](TEMPLATES.md#magic-mouth-magic-mouth-base-lbp3-ps4-user-made-mouth-g1572866).

### Frame padding (must match the game)
A submode 5 frame is 300 bits in 38 bytes, so 4 bits are left over (a submode 8 frame has 1). The game's encoder (libspeex) fills them with the
Speex terminator: a 0, then 1s. All 25,178 frames in the 72 clips of grevlar's profile end with `0111` (or `0`). JSpeex left zeros, and
Magic Mouths with those clips crashed LBP3 PS4 when placed. The mouth with the game's own clip worked, so this is the suspected cause; the
bisect mods test it. The encoder now writes the terminator; `VoipRecording.isTerminated(payload)` checks a clip, and `CheckModPlatform` reports
clips without it.

### Round trip
`tests/VoipRoundTrip.java <mouth.mod> [audio]` exports a real recording, replaces the clip with that export, exports
again and compares. On the profile's demo clip: same 309 frames, same format (rev 0x21803f9, flags 7, quality 8),
aligned to the sample, correlation 0.990 (0.968 on a second recording); the plan speaks the new clip with the right
length and keeps its mesh. The encoder feeds its input 80 samples early (the Speex NB encoder's lookahead) so the
decoded clip lines up with the audio it came from; before that, each export → replace → export drifted 10 ms.
`tests/GuiVoip.java` does the same through the context menu.

## Getting a good result within the limit
* 8 kHz means nothing above about 3.8 kHz survives, so it's telephone quality. Clear, close speech works best. Music and sibilance suffer.
* Avoid clipping. Your sample is recorded too hot. `--normalize` (peak −1 dBFS) or a negative `--gain` helps.
* Clean up and EQ before importing: cut the low rumble, gently boost 1–3 kHz. The encoder can't add back what 8 kHz removes.

## Limits and what isn't done
* A clip's SHA1 changes when its audio changes, so whatever references it (the level or plan) has to be updated.
  * The **mod** path does this automatically.
  * For a bare payload you swap in yourself, use `--match-length` and put it back where it came from. The containing resource's references to the clip's hash still need updating if the clip is stored as a separate hashed resource.
* Clips inside a level save or bigfart aren't edited in place yet. The mod path, or extract → replace → re-import, is the way for now.
* The 0x40 flag (on 24 of 155 frames in your sample) isn't understood. The encoder never sets it, just like voiptool.
  The game's own recordings also use submode 8 (flags 0x08/0x48, 10-byte frames) for near-silence; the encoder
  always writes submode 5 (0x85), which the game also uses for most frames. All 72 clips in the profile parse.
* No in-game test yet.

## Files
* `lib/cwlib/src/main/java/cwlib/io/audio/VoipRecording.java`: payload parse, inspect, decode, encode, and resource wrap.
* `lib/cwlib/src/main/java/cwlib/io/audio/VoipReplace.java`: the original's format, encode like it, repoint
  plans/levels (hash + `DialogueLengthMs`), replace in a mod.
* `lib/cwlib/src/main/java/cwlib/util/PlanCheck.java`: plan defects that crash the game (render mesh with no mesh).
* `lib/cwlib/src/main/java/cwlib/io/audio/AudioIO.java`: WAV read/write, ffmpeg fallback, resampler, normalize.
* `toolkit/src/main/java/executables/VoipTool.java`: the CLI.
* `toolkit/src/main/java/toolkit/functions/VoipCallbacks.java`: the GUI actions, wired in `Toolkit.java` (Export / Replace context menu, Tools menu).
* `lib/cwlib/pom.xml`: adds `javasound-speex` 0.9.8.
