#!/usr/bin/env python3
"""Extract logical partitions from an Android sparse/raw super image.

Uses liblp metadata and the correct linear-extent offset formula:

    start_byte = target_data * LP_SECTOR_SIZE

`target_data` is the absolute physical sector on the target block device
and must not be mixed with `first_logical_sector`.

Typical usage:
    # list partitions
    python tools/rom_part_extractor.py super.img --list

    # extract a single partition
    python tools/rom_part_extractor.py super.img system_a --out system_a.img

    # extract all partitions to a directory
    python tools/rom_part_extractor.py super.img --all --out-dir out/
"""
from __future__ import annotations

import argparse
import shutil
import struct
import sys
import tempfile
from pathlib import Path
from typing import Any, BinaryIO

SPARSE_MAGIC = 0xED26FF3A
SPARSE_HEADER = struct.Struct("<IHHHHIIII")
SPARSE_CHUNK = struct.Struct("<HHII")
CHUNK_RAW = 0xCAC1
CHUNK_FILL = 0xCAC2
CHUNK_DONT_CARE = 0xCAC3
CHUNK_CRC = 0xCAC4
LP_SECTOR_SIZE = 512


def is_sparse_image(path: Path) -> bool:
    try:
        with path.open("rb") as f:
            magic = struct.unpack("<I", f.read(4))[0]
            return magic == SPARSE_MAGIC
    except (OSError, struct.error):
        return False


def _copy_bytes(src: BinaryIO, out: BinaryIO, size: int) -> None:
    while size:
        block = src.read(min(size, 1024 * 1024))
        if not block:
            raise ValueError(f"truncated image: missing {size} bytes")
        out.write(block)
        size -= len(block)


def _copy_from_sparse(src: BinaryIO, out: BinaryIO, start: int, length: int, *, head: bool = False) -> int:
    """Copy a logical byte range without expanding skipped chunks or padding short input."""
    header = src.read(SPARSE_HEADER.size)
    if len(header) != SPARSE_HEADER.size:
        raise ValueError("truncated sparse header")
    magic, major, _, file_size, chunk_size, block, blocks, chunks, _ = SPARSE_HEADER.unpack(header)
    if magic != SPARSE_MAGIC or major != 1 or file_size < len(header) or chunk_size < SPARSE_CHUNK.size:
        raise ValueError("invalid sparse header")
    if not block or block % 4:
        raise ValueError("invalid sparse block size")
    total = block * blocks
    end = min(length, total) if head else start + length
    if end > total:
        raise ValueError("extent exceeds sparse image")
    src.seek(file_size)
    pos = 0
    for _ in range(chunks):
        if pos >= end:
            break
        header = src.read(SPARSE_CHUNK.size)
        if len(header) != SPARSE_CHUNK.size:
            raise ValueError("truncated sparse chunk header")
        kind, _, count, size = SPARSE_CHUNK.unpack(header)
        src.seek(chunk_size - len(header), 1)
        payload = size - chunk_size
        size = count * block
        if kind == CHUNK_CRC and size == 0 and payload == 4:
            src.seek(4, 1)
            continue
        if kind not in (CHUNK_RAW, CHUNK_FILL, CHUNK_DONT_CARE) or pos + size > total:
            raise ValueError(f"invalid sparse chunk {kind:#x}")
        expected = size if kind == CHUNK_RAW else (4 if kind == CHUNK_FILL else 0)
        if payload != expected:
            raise ValueError("invalid sparse payload size")
        skip = min(size, max(0, start - pos))
        take = min(size, end - pos) - skip
        if kind == CHUNK_RAW:
            src.seek(skip, 1)
            _copy_bytes(src, out, take)
        else:
            pattern = src.read(4) if kind == CHUNK_FILL else bytes(4)
            if len(pattern) != 4:
                raise ValueError("truncated sparse fill")
            if take:
                phase = skip % 4
                pattern = pattern[phase:] + pattern[:phase]
                data = pattern * min(256 * 1024, (take + 3) // 4)
                while take:
                    written = min(take, len(data))
                    out.write(data[:written])
                    take -= written
        pos += size
    if pos < end:
        raise ValueError("incomplete sparse image")
    return end - start


def unsparse_head(src: Path, dst: Path, max_bytes: int) -> int:
    with src.open("rb") as source, dst.open("xb") as out:
        return _copy_from_sparse(source, out, 0, max_bytes, head=True)


def try_import_liblp() -> Any:
    try:
        import liblp

        return liblp
    except ImportError:
        return None


def read_metadata(super_path: Path, liblp: Any) -> Any:
    """Return liblp metadata for a sparse or raw super image."""
    if is_sparse_image(super_path):
        with tempfile.TemporaryDirectory(prefix="rom_part_extractor_") as tmp:
            raw = Path(tmp) / "super_head.raw"
            unsparse_head(super_path, raw, 8 * 1024 * 1024)
            return liblp.ReadMetadata(str(raw), 0)
    else:
        return liblp.ReadMetadata(str(super_path), 0)


def estimate_partition_size(super_path: Path, part_name: str, liblp: Any) -> int | None:
    """Return the extracted size in bytes for `part_name`, or None on error."""
    try:
        metadata = read_metadata(super_path, liblp)
    except Exception:
        return None
    for p in metadata.partitions:
        name = p.name.decode("utf-8", "replace").rstrip("\x00")
        if name != part_name:
            continue
        return sum(metadata.extents[ei].num_sectors * LP_SECTOR_SIZE for ei in range(
            p.first_extent_index, p.first_extent_index + p.num_extents
        ) if ei < len(metadata.extents))
    return None


def check_disk_space(path: Path, needed_bytes: int) -> None:
    """Raise RuntimeError if the filesystem at `path` cannot fit `needed_bytes`."""
    parent = path.resolve()
    while not parent.exists() and parent != parent.parent:
        parent = parent.parent
    free = shutil.disk_usage(parent).free
    if needed_bytes > free:
        raise RuntimeError(
            f"insufficient disk space at {parent}: need {needed_bytes} bytes, "
            f"have {free} bytes"
        )


def extract_partition(
    super_path: Path,
    part_name: str,
    out_path: Path,
    liblp: Any,
    verify: bool = True,
) -> dict[str, Any]:
    """Extract `part_name` from `super_path` to `out_path`."""
    metadata = read_metadata(super_path, liblp)

    if not metadata.partitions:
        raise ValueError(f"{super_path}: no logical partitions")

    if len(metadata.block_devices) == 0:
        raise ValueError(f"{super_path}: no block devices")

    super_device_index = next((i for i, bd in enumerate(metadata.block_devices)
                               if bd.partition_name.rstrip(b"\0") == b"super"), 0)

    for p in metadata.partitions:
        name = p.name.decode("utf-8", "replace").rstrip("\x00")
        if name != part_name:
            continue

        warnings: list[str] = []
        extent_count = 0

        sparse = is_sparse_image(super_path)
        with super_path.open("rb") as sf, out_path.open("wb") as out:
            for ei in range(p.first_extent_index, p.first_extent_index + p.num_extents):
                if ei >= len(metadata.extents):
                    warnings.append(f"extent index {ei} out of range")
                    break
                ext = metadata.extents[ei]

                if ext.target_type == liblp.LP_TARGET_TYPE_ZERO:
                    # Preserve logical offsets without allocating a zero-filled extent.
                    out.seek(ext.num_sectors * LP_SECTOR_SIZE, 1)
                    out.truncate()
                    extent_count += 1
                    continue

                if ext.target_type != liblp.LP_TARGET_TYPE_LINEAR:
                    warnings.append(
                        f"extent {ei} has unsupported target_type {ext.target_type}; skipped"
                    )
                    continue

                if ext.target_source >= len(metadata.block_devices):
                    warnings.append(
                        f"extent {ei} target_source {ext.target_source} out of range; skipped"
                    )
                    continue

                bd = metadata.block_devices[ext.target_source]
                bd_name = bd.partition_name.decode("utf-8", "replace").rstrip("\x00")

                if ext.target_source != super_device_index:
                    warnings.append(
                        f"extent {ei} maps to block device {bd_name} (index {ext.target_source}), "
                        f"not the super image; cannot extract from super.img"
                    )
                    continue

                start_sector = int(ext.target_data)
                num_sectors = int(ext.num_sectors)
                end_sector = start_sector + num_sectors

                if verify:
                    if start_sector < bd.first_logical_sector:
                        warnings.append(
                            f"extent {ei} starts at sector {start_sector}, "
                            f"before block device {bd_name} first_logical_sector {bd.first_logical_sector}"
                        )
                    max_sectors = bd.size // LP_SECTOR_SIZE
                    if end_sector > max_sectors:
                        warnings.append(
                            f"extent {ei} ends at sector {end_sector}, "
                            f"past block device {bd_name} size {max_sectors} sectors"
                        )

                start_byte = start_sector * LP_SECTOR_SIZE
                length = num_sectors * LP_SECTOR_SIZE

                if sparse:
                    sf.seek(0)
                    _copy_from_sparse(sf, out, start_byte, length)
                else:
                    sf.seek(start_byte)
                    _copy_bytes(sf, out, length)

                extent_count += 1

        return {
            "partition_name": name,
            "extracted_bytes": out_path.stat().st_size if out_path.exists() else 0,
            "num_extents": p.num_extents,
            "extracted_extents": extent_count,
            "warnings": warnings,
        }

    raise ValueError(f"partition '{part_name}' not found in {super_path}")


def cleanup_tree(path: Path, label: str = "temporary workdir") -> None:
    if not path.exists():
        return
    try:
        if path.is_dir():
            shutil.rmtree(path)
        else:
            path.unlink()
    except OSError as e:
        size = (
            sum(f.stat().st_size for f in path.rglob("*") if f.is_file())
            if path.is_dir()
            else path.stat().st_size
        )
        print(
            f"WARNING: failed to clean up {label}: {path} ({e}); "
            f"leftover size: {size} bytes",
            file=sys.stderr,
        )


def list_partitions(super_path: Path, liblp: Any) -> list[str]:
    metadata = read_metadata(super_path, liblp)
    return [
        p.name.decode("utf-8", "replace").rstrip("\x00")
        for p in metadata.partitions
    ]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Extract logical partitions from an Android super image."
    )
    parser.add_argument("super", type=Path, help="Sparse or raw super image.")
    parser.add_argument("partition", nargs="?", help="Partition name to extract.")
    parser.add_argument("--out", type=Path, help="Output image file. If omitted, a temporary workdir is used and cleaned unless --keep-workdir is set.")
    parser.add_argument("--out-dir", type=Path, help="Output directory for --all. If omitted with --all, a temporary workdir is used and cleaned unless --keep-workdir is set.")
    parser.add_argument("--list", action="store_true", help="List partitions.")
    parser.add_argument("--all", action="store_true", help="Extract all partitions.")
    parser.add_argument("--no-verify", action="store_true", help="Skip extent bounds verification.")
    parser.add_argument("--keep-workdir", action="store_true", help="Keep the temporary workdir used for extraction.")
    args = parser.parse_args(argv)

    liblp = try_import_liblp()
    if liblp is None:
        print("ERROR: liblp Python package not installed", file=sys.stderr)
        return 2

    if args.list:
        for name in list_partitions(args.super, liblp):
            print(name)
        return 0

    if args.all:
        if args.out_dir:
            work_dir = args.out_dir
            work_dir.mkdir(parents=True, exist_ok=True)
        else:
            work_dir = Path(tempfile.mkdtemp(prefix="rom_part_extractor_"))
        try:
            for name in list_partitions(args.super, liblp):
                out = work_dir / f"{name}.img"
                estimated = estimate_partition_size(args.super, name, liblp)
                if estimated is not None:
                    check_disk_space(out, estimated)
                result = extract_partition(
                    args.super, name, out, liblp, verify=not args.no_verify
                )
                print(result)
        finally:
            if not args.keep_workdir and not args.out_dir:
                cleanup_tree(work_dir, label="temporary workdir")
        return 0

    if not args.partition:
        print("ERROR: specify a partition name or --list", file=sys.stderr)
        return 1

    if args.out:
        out = args.out
        work_dir = None
    else:
        work_dir = Path(tempfile.mkdtemp(prefix="rom_part_extractor_"))
        out = work_dir / f"{args.partition}.img"

    try:
        estimated = estimate_partition_size(args.super, args.partition, liblp)
        if estimated is not None:
            print(f"estimated extracted size: {estimated} bytes")
            check_disk_space(out, estimated)
        result = extract_partition(
            args.super, args.partition, out, liblp, verify=not args.no_verify
        )
        print(result)
    finally:
        if not args.keep_workdir and not args.out:
            if out.exists():
                cleanup_tree(out, label="temporary partition")
            if work_dir is not None and work_dir.exists():
                cleanup_tree(work_dir, label="temporary workdir")
    return 0


if __name__ == "__main__":
    sys.exit(main())
