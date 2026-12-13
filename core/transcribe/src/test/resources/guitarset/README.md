# GuitarSet regression clips

These test-only excerpts are adapted from [GuitarSet v1.1.0](https://doi.org/10.5281/zenodo.3371780)
by Qingyang Xi, Rachel M. Bittner, Johan Pauwels, Xuzhou Ye and Juan Pablo Bello.
The source recordings, annotations and excerpts are licensed under
[Creative Commons Attribution 4.0 International](https://creativecommons.org/licenses/by/4.0/).
See Xi et al., *GuitarSet, A Dataset for Guitar Transcription*, ISMIR 2018.

The corpus contains the first ten seconds of one solo and accompaniment pair
for each of six players. Microphone audio is downsampled from 44.1 kHz to 22.05 kHz.
The manifest contains source IDs, excerpt boundaries, SHA-256 hashes, tempo, reference
chords and per-string JAMS notes. Each note gives onset and end in seconds, rounded
MIDI pitch, TAB string number (1 is high E) and fret. Known annotation errors
[4](https://github.com/marl/GuitarSet/issues/4) and [5](https://github.com/marl/GuitarSet/issues/5)
are excluded. No recording or annotation is packaged in the application.

## Reproduction

Place the original annotation.zip and audio_mono-mic.zip from the DOI above in a local
directory. Run the following from the repository root with Python 3.11+, NumPy and SciPy.
The supplied script verifies both upstream archive checksums and never downloads files.

```sh
python3 -B scripts/prepare_guitarset.py /path/to/archives
./gradlew :core:transcribe:testDebugUnitTest --tests '*GuitarSetBenchmarkTest'
```

For a larger local run, add `--all --output /tmp/guitarset-full` to the Python
command and `-Dfretlogic.guitarset.dir=/tmp/guitarset-full` to Gradle. This mode
only reports measurements. The default test checks the committed baseline.

## Reading the report

The test runs the production pipeline with automatic tempo and chord detection.
It evaluates the final TAB against the annotated audio timeline, joining ties.
The report in `core/transcribe/build/reports/guitarset/metrics.txt` gives each clip
and the unweighted average. Note F1 requires equal MIDI pitch and onsets within 50 ms.
Offset F1 additionally requires ends within 50 ms or 20% of the annotated duration,
whichever is greater. String/fret accuracy is the exact position fraction of matched
notes. Pitch equivalence is the fraction of reference notes recovered on any string.
Rhythm F1 additionally checks onset and duration on the annotated sixteenth-note grid.
Chord accuracy samples root and quality every 100 ms. Beat error is absolute BPM error.

The baseline is a regression reference for these excerpts only. Do not update it
automatically. Investigate any decrease over 0.01 mean note F1 or string/fret accuracy,
or over 0.05 note F1 for any one clip. Illegal positions and same-string onset collisions
fail independently.
