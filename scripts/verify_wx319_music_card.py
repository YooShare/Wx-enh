#!/usr/bin/env python3
"""Check type-76 album-cover metadata contracts in exact WeChat 8.0.78/8.0.80 APKs.

APK-only standard-library evidence check. It verifies the SDK thumb-path/hash fields,
AppInfo URL -> music metadata mapping, XML writer tag, and the extra typed AppMsgLogic
send overload used by the module. It does not execute APK code or prove device UI behavior.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile

from apk_evidence.dex import Dex

TARGETS = {
    "8.0.78": {
        "bytes": 280_614_450,
        "sha256": "41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba",
        "version_code": 3180,
    },
    "8.0.80": {
        "bytes": 286_320_088,
        "sha256": "024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152",
        "version_code": 3220,
    },
}
WX_MESSAGE = "Lcom/tencent/mm/opensdk/modelmsg/WXMediaMessage;"
WX_MUSIC_VIDEO = "Lcom/tencent/mm/opensdk/modelmsg/WXMusicVideoObject;"
APP_INFO = "Lcom/tencent/mm/pluginsdk/model/app/a;"
APP_MSG_LOGIC = "Lcom/tencent/mm/pluginsdk/model/app/k0;"
MUSIC_INFO = "Lcom/tencent/mm/pluginsdk/ui/tools/i0;"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def inspect(apk, version):
    expected = TARGETS[version]
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    actual_hash = digest.hexdigest()
    require(apk.stat().st_size == expected["bytes"] and actual_hash == expected["sha256"],
            version + " APK identity mismatch")

    classes = {}
    methods = []
    dex_names = []
    with zipfile.ZipFile(apk) as archive:
        require(archive.testzip() is None, version + " APK ZIP integrity failed")
        dex_names = sorted(
            (name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)),
            key=lambda name: int(re.search(r"\d+", name).group()) if re.search(r"\d+", name) else 1,
        )
        for name in dex_names:
            dex = Dex(archive.read(name), name)
            for meta, class_data in dex.classes():
                fields, class_methods = dex.members(class_data)
                if meta["descriptor"] in (WX_MUSIC_VIDEO, APP_INFO, MUSIC_INFO):
                    classes[meta["descriptor"]] = {"dex": name, "fields": fields, "methods": class_methods,
                                                    "dex_reader": dex}
                for index, access, code in class_methods:
                    signature = dex.method(index)
                    if signature.startswith(APP_MSG_LOGIC + "->"):
                        methods.append({"signature": signature, "access": access,
                                        "evidence": dex.evidence(index, access, code)})

    require(WX_MUSIC_VIDEO in classes, version + " WXMusicVideoObject is missing")
    music = classes[WX_MUSIC_VIDEO]
    field_names = {item["signature"].split("->", 1)[1].split(":", 1)[0] for item in music["fields"]}
    require({"hdAlbumThumbFilePath", "hdAlbumThumbFileHash", "musicUrl", "musicDataUrl"} <= field_names,
            version + " SDK music-video thumb fields are missing")
    serialize = None
    for index, access, code in music["methods"]:
        signature = music["dex_reader"].method(index)
        if signature.endswith("->serialize(Landroid/os/Bundle;)V"):
            serialize = music["dex_reader"].evidence(index, access, code)
            break
    require(serialize is not None, version + " WXMusicVideoObject serializer is missing")
    serializer_keys = set(serialize["strings"])
    require("_wxmusicvideoobject_hdAlbumThumbFilePath" in serializer_keys and
            "_wxmusicvideoobject_hdAlbumThumbFileHash" in serializer_keys,
            version + " SDK serializer omits thumb path/hash")

    app_info = classes.get(APP_INFO)
    require(app_info is not None, version + " AppInfo metadata class is missing")
    app_info_fields = {item["signature"].split("->", 1)[1].split(":", 1)[0]: item
                       for item in app_info["fields"]}
    require("c" in app_info_fields and app_info_fields["c"]["signature"].endswith(":Ljava/lang/String;"),
            version + " AppInfo album URL field contract changed")

    route_prototype = WX_MESSAGE + "Ljava/lang/String;" + APP_INFO + ")Ljava/lang/String;"
    route = next((item for item in methods if item["signature"].startswith(APP_MSG_LOGIC + "->")
                  and item["signature"].endswith(route_prototype)), None)
    require(route is not None and route["access"] & 8,
            version + " typed AppInfo -> music metadata route is missing")
    route_fields = route["evidence"]["fields"]
    url_reads = [i for i, field in enumerate(route_fields)
                 if field["target"] == APP_INFO + "->c:Ljava/lang/String;" and field["opcode"] == 0x54]
    album_writes = [i for i, field in enumerate(route_fields)
                    if field["target"] == MUSIC_INFO + "->b:Ljava/lang/String;" and field["opcode"] == 0x5b]
    require(any(read < write for read in url_reads for write in album_writes),
            version + " AppInfo.c -> music metadata album URL dataflow is unproven")

    send_params = WX_MESSAGE + "Ljava/lang/String;" * 3 + "I" + "Ljava/lang/String;" * 2 + "I" + APP_INFO
    send_pattern = re.compile(re.escape(APP_MSG_LOGIC) + r"->[^()]+\(" + re.escape(send_params) + r"\)I")
    send_candidates = [item for item in methods if send_pattern.fullmatch(item["signature"])
                       and item["access"] & 8]
    require(len(send_candidates) == 1,
            version + " expected one exact static 9-parameter AppInfo AppMsgLogic overload")

    music_info = classes.get(MUSIC_INFO)
    require(music_info is not None, version + " music metadata serializer class is missing")
    xml_writer = None
    for index, access, code in music_info["methods"]:
        evidence = music_info["dex_reader"].evidence(index, access, code)
        if "<songalbumurl>" in evidence["strings"] and "</songalbumurl>" in evidence["strings"]:
            if any(field["target"] == MUSIC_INFO + "->b:Ljava/lang/String;" and field["opcode"] == 0x54
                   for field in evidence["fields"]):
                xml_writer = evidence
                break
    require(xml_writer is not None, version + " music metadata b -> songalbumurl writer is missing")

    return {
        "version": version,
        "version_code": expected["version_code"],
        "apk_bytes": expected["bytes"],
        "apk_sha256": actual_hash,
        "dex_files": len(dex_names),
        "sdk_thumb_fields": ["hdAlbumThumbFilePath", "hdAlbumThumbFileHash"],
        "appinfo_album_url_field": "c:Ljava/lang/String;",
        "appinfo_to_xml_field": "AppInfo.c -> music metadata b -> <songalbumurl>",
        "appmsg_send_overload": send_candidates[0]["signature"],
        "checks": "PASS: exact APK identity, WXMusicVideoObject thumb serializer, AppInfo URL dataflow, songalbumurl writer, typed AppMsgLogic overload",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk-8078", required=True, type=Path)
    parser.add_argument("--apk-8080", required=True, type=Path)
    args = parser.parse_args()
    result = [inspect(args.apk_8078.resolve(strict=True), "8.0.78"),
              inspect(args.apk_8080.resolve(strict=True), "8.0.80")]
    print(json.dumps({"status": "PASS", "targets": result}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
