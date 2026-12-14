"""Validate the generated score using independent parsers and a notation engine.

Install mido, verovio and lxml in a separate Python environment. Supply the
directory of the MusicXML 4.0 schema with musicxml.xsd, xml.xsd and xlink.xsd.
"""
import argparse
from pathlib import Path

import mido
import verovio
from lxml import etree


def validate_midi(path):
    song = mido.MidiFile(path)
    assert song.type == 1 and song.ticks_per_beat == 960 and len(song.tracks) == 3
    assert abs(song.length - 4) < 0.00001
    assert any(item.type == "set_tempo" and item.tempo == 500000 for item in song.tracks[0])
    for track, first_pitch, count in zip(song.tracks[1:], [40, 28], [7, 5]):
        current = 0
        active = {}
        played = []
        for message in track:
            current += message.time
            if message.type == "note_on" and message.velocity:
                assert (message.channel, message.note) not in active
                active[message.channel, message.note] = current
            elif message.type in ("note_off", "note_on"):
                played.append((message.note, active.pop((message.channel, message.note)), current))
        assert not active and current == 7680 and len(played) == count
        assert (first_pitch, 0, 320) in played
        assert any(start == 2880 and end == 4800 for _, start, end in played)


def validate_xml(path, directory):
    schema_bytes = (directory / "musicxml.xsd").read_bytes()
    for name in ["xml.xsd", "xlink.xsd"]:
        schema_bytes = schema_bytes.replace(
            f"http://www.musicxml.org/xsd/{name}".encode(), (directory / name).resolve().as_uri().encode()
        )
    schema = etree.XMLSchema(etree.fromstring(schema_bytes, etree.XMLParser(no_network=True)))
    document = etree.parse(str(path))
    schema.assertValid(document)
    for measure in document.xpath("//measure"):
        pos = 0
        for element in measure:
            ticks = int(element.findtext("duration", default="0"))
            if element.tag == "backup":
                pos -= ticks
            elif element.tag == "note" and element.find("chord") is None:
                pos += ticks
            assert 0 <= pos <= 48
        assert pos == 48
        assert all(note.get("dynamics") == "0" for note in measure.xpath('note[pitch and staff="2"]'))
    assert document.xpath("//harmony/root/root-step/text()") == ["D"]
    engine = verovio.toolkit()
    assert engine.loadFile(str(path)) and engine.getPageCount() > 0
    preview = engine.renderToSVG(1)
    assert "<svg" in preview and 'class="note"' in preview
    (path.parent / "Preview.svg").write_text(preview, encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("schema", type=Path)
    parser.add_argument("--directory", type=Path, default=Path("core/theory/build/reports/exports"))
    args = parser.parse_args()
    validate_midi(args.directory / "Practice.mid")
    validate_xml(args.directory / "Practice.musicxml", args.schema)
    print("PASS: MIDI readback, MusicXML 4.0 validation and Verovio engraving")
