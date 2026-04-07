export function codePointLength(value: string): number {
  return Array.from(value).length;
}

export function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

export function codeUnitOffsetFromCodePointOffset(value: string, codePointOffset: number): number {
  const target = clamp(codePointOffset, 0, codePointLength(value));
  let seen = 0;
  let index = 0;

  while (index < value.length && seen < target) {
    const codePoint = value.codePointAt(index);
    if (codePoint == null) {
      break;
    }
    index += codePoint > 0xffff ? 2 : 1;
    seen += 1;
  }

  return index;
}

export function codePointOffsetFromCodeUnitOffset(value: string, codeUnitOffset: number): number {
  const target = clamp(codeUnitOffset, 0, value.length);
  let seen = 0;
  let index = 0;

  while (index < target) {
    const codePoint = value.codePointAt(index);
    if (codePoint == null) {
      break;
    }
    index += codePoint > 0xffff ? 2 : 1;
    seen += 1;
  }

  return seen;
}

export function sliceByCodePoints(
  value: string,
  startInclusive: number,
  endExclusive = codePointLength(value)
): string {
  const start = codeUnitOffsetFromCodePointOffset(value, startInclusive);
  const end = codeUnitOffsetFromCodePointOffset(value, endExclusive);
  return value.slice(start, end);
}
