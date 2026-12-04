"""Install the exact official ARM64 executable and bundle its corresponding source and nets."""
from pathlib import Path
import hashlib
import shutil
import tarfile
import tempfile
import urllib.request

release = 'https://github.com/official-stockfish/Stockfish/releases/download/sf_18/stockfish-android-armv8.tar'
expected = 'e2eca54b0e3189ec7de338133c2b34fa8f5cdec3d2473519b414a5cb6815e768'
target = Path('app/src/main/jniLibs/arm64-v8a/libstockfish.so')
target.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory() as work:
    root = Path(work)
    download = root / 'release.tar'
    urllib.request.urlretrieve(release, download)
    if hashlib.sha256(download.read_bytes()).hexdigest() != expected:
        raise ValueError('Stockfish release checksum mismatch')
    with tarfile.open(download) as archive:
        archive.extractall(root, filter='data')
    source = root / 'stockfish'
    shutil.move(source / 'stockfish-android-armv8', target)
    for name in ['nn-c288c895ea92.nnue', 'nn-37f18f62d772.nnue']:
        path = source / 'src' / name
        urllib.request.urlretrieve('https://raw.githubusercontent.com/official-stockfish/networks/master/'+name, path)
        if not hashlib.sha256(path.read_bytes()).hexdigest().startswith(name[3:15]):
            raise ValueError('Network checksum mismatch')
    with tarfile.open('Stockfish-18-source.tar.gz','w:gz') as archive:
        archive.add(source, arcname='Stockfish-18')
