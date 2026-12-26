#!/usr/bin/env python3
"""Score swipe typing on synthetic paths: how often the first word is right, how often the word is typed or in
the strip (top 4), and the time per swipe. The paths are swipe_paths.py's, the same ones the iPhone replay reads,
from the held-out sentences; each is decoded by the keyboard's own SwipeReader (SwipeReplay.java) on the host
JVM, or with --device on an emulator or phone against the installed APK, as replay.sh runs the tap replay.

  benchmark/typing/swipe-bench.py [LANG ...] [--noise typical] [--device SERIAL] [--out DIR]
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[1]
MODELS = ANDROID / 'app/src/main/assets/typing'
# Automatic, for the languages its code names, reads each one's sentences and those that change language
# (multilingual_set.py), swiped on its own keys (Spanish's).
SENTENCES = {'auto:en,es': ['en', 'es', 'mix'], 'auto:en,es,pt,fr': ['en', 'es', 'mix', 'pt', 'fr', 'mix-pt', 'mix-fr']}
SENTENCES['auto:en,es,pt,fr,it'] = SENTENCES['auto:en,es,pt,fr'] + ['it', 'mix-it']
LANGUAGES = ['en', 'es', 'de', 'nb', 'fr', 'it', 'pt', *SENTENCES]


def paths(lang, noise, out, keys):
    """The path set, made once per language and noise."""
    target = out / (f'{lang}-{noise}.tsv.gz' if keys == lang else f'{lang}-on-{keys}-{noise}.tsv.gz')
    if not target.is_file():
        subprocess.run(['python3', HERE / 'swipe_paths.py', lang, target, '--noise', noise, '--keys', keys], check=True)
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('languages', nargs='*', help=' '.join(LANGUAGES) + ' (default: all)')
    parser.add_argument('--noise', default='typical', choices=['typical', 'neat', 'sloppy', 'none'])
    parser.add_argument('--reference', action='store_true', help='use the original canonical swipe grid for comparison')
    parser.add_argument('--device', help='adb serial: run on the device against the installed APK')
    parser.add_argument('--out', type=Path, default=ANDROID / 'build/swipe-bench')
    args = parser.parse_args()
    if not set(args.languages) <= set(LANGUAGES):
        parser.error('languages: ' + ' '.join(LANGUAGES))
    args.languages = args.languages or LANGUAGES
    args.out.mkdir(parents=True, exist_ok=True)
    jdk = Path(os.environ['JAVA_HOME']) / 'bin' if 'JAVA_HOME' in os.environ else Path('')
    with tempfile.TemporaryDirectory() as scratch:
        tmp = Path(scratch)
        cp = tmp / 'classpath'
        subprocess.run([ANDROID / 'gradlew', '-q', '-I', HERE / 'gate-classpath.gradle', ':app:typingGateClasspath',
                        '-x', 'prepareSpeechModel', '-PgateClasspath=' + str(cp)], cwd=ANDROID, check=True)
        classes = tmp / 'classes'
        subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '--release', '8', '-Xlint:-options', '-cp', cp.read_text(), '-d', classes,
                        HERE / 'SwipeReplay.java', HERE / 'ReplayGeometry.java'], check=True)
        if args.device:
            adb = ['adb', '-s', args.device]
            sdk = Path(os.environ['ANDROID_HOME'])
            lib = sdk / 'platforms/android-36/android.jar'
            tools = max((sdk / 'build-tools').iterdir())
            subprocess.run([jdk / 'jar', 'cf', tmp / 'replay.jar', '-C', classes, '.'], check=True)
            subprocess.run([tools / 'd8', '--min-api', '31', '--lib', lib, '--output', tmp / 'replay-dex.jar', tmp / 'replay.jar'], check=True)
            dev = '/data/local/tmp/hex-swipe'
            subprocess.run(adb + ['shell', 'mkdir', '-p', dev], check=True)
            subprocess.run(adb + ['push', tmp / 'replay-dex.jar', dev + '/replay.jar'], check=True, capture_output=True)
            subprocess.run(adb + ['push', MODELS / 'never-suggest.tsv', dev], check=True, capture_output=True)
            apk = subprocess.check_output(adb + ['shell', 'pm', 'path', 'com.hex.droid'], text=True).strip().removeprefix('package:')
        for lang, spoken in [(lang, spoken) for lang in args.languages for spoken in SENTENCES.get(lang, [lang])]:
            file = lang.split(':')[0]
            name = lang if spoken == lang else f'{lang}-{spoken}'.replace(':', '-')
            source = paths(spoken, args.noise, args.out, file)
            words = args.out / f'{name}-{args.noise}-words.tsv'
            # Held-out words an earlier model lacked, swiped and scored apart (SwipeReplay --outside).
            listed = HERE / f'swipe-outside-{spoken}.txt'
            outside = ['--outside', listed] if listed.is_file() else []
            reference = ['--reference'] if args.reference else []
            if args.device:
                for side in ['hextm', 'capitals', 'valid', 'langs']:
                    subprocess.run(adb + ['shell', 'rm', '-f', f'{dev}/{file}.{side}'], check=True)
                    if (MODELS / f'{file}.{side}').is_file():
                        subprocess.run(adb + ['push', MODELS / f'{file}.{side}', dev], check=True, capture_output=True)
                subprocess.run(adb + ['push', source, f'{dev}/{source.name}'], check=True, capture_output=True)
                if outside:
                    subprocess.run(adb + ['push', listed, f'{dev}/{listed.name}'], check=True, capture_output=True)
                report = subprocess.check_output(adb + ['shell', f'CLASSPATH={dev}/replay.jar:{apk} app_process /system/bin '
                                                        f'local.hex.bench.SwipeReplay {dev}/{file}.hextm {lang} {dev}/{source.name} {dev}/words.tsv'
                                                        + (f' --outside {dev}/{listed.name}' if outside else '')
                                                        + (' --reference' if reference else '')], text=True)
                subprocess.run(adb + ['shell', 'rm', f'{dev}/{source.name}'], check=True)
                subprocess.run(adb + ['pull', dev + '/words.tsv', words], check=True, capture_output=True)
            else:
                report = subprocess.check_output([jdk / 'java', '-Xmx1g', '-Dfile.encoding=UTF-8', '-cp', str(classes) + os.pathsep + cp.read_text(),
                                                  'local.hex.bench.SwipeReplay', MODELS / f'{file}.hextm', lang, source, words] + outside + reference, text=True)
            (args.out / f'{name}-{args.noise}{"-device" if args.device else ""}.txt').write_text(report)
            print(report, flush=True)


main()
