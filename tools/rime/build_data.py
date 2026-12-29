#!/usr/bin/env python3
"""Build the isolated yan_t9 Rime profile (White Frost words, no grammar model).

Sources are downloaded by fetch_sources.sh with pinned SHA-256 hashes.
The compiled profile is loaded read-only by librime on Android; no user dict.
"""
import argparse
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
ASSET = ROOT / 'app/src/main/assets/wubi_lexicon.tsv'

SCHEMA = '''schema:
  schema_id: yan_t9
  name: Yan T9 Wubi
  version: '1'
menu:
  page_size: 9
engine:
  processors: [speller, navigator, express_editor]
  segmentors: [abc_segmentor, fallback_segmentor]
  translators: [script_translator]
speller:
  alphabet: '123456789'
  initials: '123456789'
  delimiter: " '"
translator:
  dictionary: yan_t9
  enable_user_dict: false
  enable_sentence: true
  enable_completion: false
  enable_word_completion: false
  max_homophones: 32
  max_homographs: 32
  max_sentences: 5
  sentence_cutoff_threshold: 1.0
  contextual_suggestions: false
'''


def frost(path):
    data = False
    with path.open(encoding='utf-8') as f:
        for line in f:
            if line.strip() == '...':
                data = True
                continue
            if not data or line.startswith('#'):
                continue
            parts = line.rstrip('\n').split('\t')
            if len(parts) >= 3 and parts[2].isdigit():
                yield parts[0], int(parts[2])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--sources', required=True, type=Path)
    ap.add_argument('--work', required=True, type=Path)
    ap.add_argument('--lexicon', default=ASSET, type=Path)
    args = ap.parse_args()
    args.work.mkdir(parents=True, exist_ok=True)
    lexicon = {}
    for line in args.lexicon.read_text(encoding='utf-8').splitlines():
        parts = line.split('\t')
        if len(parts) >= 3:
            lexicon[parts[0]] = (parts[1], max(1, int(float(parts[2]))))
    chars = {}
    for name in ('8105', '41448'):
        for word, weight in frost(args.sources / f'{name}.dict.yaml'):
            if word in lexicon:
                chars.setdefault(word, max(1, weight))
    print(f'Android characters: {len(lexicon)}; White Frost weight coverage: {len(chars)}', flush=True)
    out = args.work
    (out / 'yan_t9.schema.yaml').write_text(SCHEMA, encoding='utf-8')
    (out / 'default.yaml').write_text('config_version: "1"\nschema_list:\n  - schema: yan_t9\n', encoding='utf-8')
    seen = set()
    with (out / 'yan_t9.dict.yaml').open('w', encoding='utf-8') as f:
        f.write('---\nname: yan_t9\nversion: "1"\nsort: by_weight\nuse_preset_vocabulary: false\n...\n')
        for word, (code, weight) in lexicon.items():
            f.write(f'{word}\t{code}\t{chars.get(word, weight)}\n')
        for name in ('base', 'ext'):
            for word, weight in frost(args.sources / f'{name}.dict.yaml'):
                if len(word) < 2 or word in seen:
                    continue
                if any(c not in lexicon for c in word):
                    continue
                seen.add(word)
                code = ' '.join(lexicon[c][0] for c in word)
                f.write(f'{word}\t{code}\t{max(1, weight)}\n')
    print(f'Words: {len(seen)}; characters: {len(lexicon)}', flush=True)


if __name__ == '__main__':
    main()
