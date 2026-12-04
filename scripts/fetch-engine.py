"""Install the exact official ARM64 executable and bundle its corresponding source and nets."""
from pathlib import Path
import hashlib
import subprocess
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
    # The pinned release already embeds both unmodified training networks.
    executable = target.read_bytes()
    networks = [
        ('nn-37f18f62d772.nnue', 109028784, 3519630, '37f18f62d772f3107e1d6aaca3898c130c3c86f2ab63e6555fbbca20635a899d'),
        ('nn-c288c895ea92.nnue', 109168, 108919594, 'c288c895ea924429ea9092e3f36b2b3c1f00f2a3a4c759ff7e57e79e3b43e4a7'),
    ]
    for name, offset, length, digest in networks:
        data = executable[offset:offset+length]
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError('Embedded network checksum mismatch')
        (source / 'src' / name).write_bytes(data)
    with tarfile.open('Stockfish-18-source.tar.gz','w:gz') as archive:
        archive.add(source, arcname='Stockfish-18')
    # Relink the official sources for 4 KB and 16 KB Android kernels.
    subprocess.run(['make', '-j3', 'build', 'ARCH=armv8', 'COMP=ndk',
                    'EXTRALDFLAGS=-static -Wl,-z,max-page-size=16384'], cwd=source/'src', check=True)
    subprocess.run(['llvm-strip', 'stockfish'], cwd=source/'src', check=True)
    shutil.copy2(source/'src'/'stockfish',target)
