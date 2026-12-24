export type ParsedInlineField = {
  key: string;
  value: string | null;
  metadata: boolean;
};

export type ParsedInlineMarkup = {
  shape: "opening" | "self-closing" | "closing";
  kind: "fmt" | "ph" | "code";
  semantics: ParsedInlineField[];
  fallback: string;
};

export type InlineMarkupPart =
  | { type: "text"; value: string }
  | { type: "markup"; value: string; parsed: ParsedInlineMarkup };

export type InlineMarkupChipTone =
  | "yellow"
  | "green"
  | "teal"
  | "blue"
  | "indigo"
  | "purple"
  | "orange"
  | "rose";

const RESERVED_METADATA_KEYS = new Set(["_id", "_class"]);

export function parseInlineMarkupToken(value: string): ParsedInlineMarkup | null {
  const trimmed = value.trim();
  if (!trimmed.startsWith("<") || findTagEnd(trimmed, 0) !== trimmed.length) {
    return null;
  }

  let inner = trimmed.slice(1, -1).trim();
  const closing = inner.startsWith("/");
  if (closing) {
    inner = inner.slice(1).trimStart();
  }

  let selfClosing = false;
  if (!closing) {
    const slashIndex = lastNonWhitespaceIndex(inner);
    if (slashIndex >= 0 && inner.charAt(slashIndex) === "/") {
      selfClosing = true;
      inner = inner.slice(0, slashIndex).trimEnd();
    }
  }

  const separator = inner.indexOf(":");
  if (separator <= 0) {
    return null;
  }

  const kind = toKind(inner.slice(0, separator).trim());
  if (!kind) {
    return null;
  }

  const payload = inner.slice(separator + 1).trim();
  const semantics = parsePayload(payload);
  const firstVisible = semantics.find((field) => !field.metadata);
  const fallback =
    firstVisible == null
      ? payload || kind
      : firstVisible.value
        ? `${firstVisible.key}=${firstVisible.value}`
        : firstVisible.key;

  return {
    shape: closing ? "closing" : selfClosing ? "self-closing" : "opening",
    kind,
    semantics,
    fallback,
  };
}

export function tokenizeInlineMarkup(value: string): InlineMarkupPart[] {
  if (!value) {
    return [];
  }

  const parts: InlineMarkupPart[] = [];
  let textStart = 0;
  let index = 0;

  while (index < value.length) {
    if (value[index] !== "<") {
      index += 1;
      continue;
    }

    const tagEnd = findTagEnd(value, index);
    if (tagEnd < 0) {
      index += 1;
      continue;
    }

    const rawToken = value.slice(index, tagEnd);
    const parsed = parseInlineMarkupToken(rawToken);
    if (!parsed) {
      index += 1;
      continue;
    }

    if (textStart < index) {
      parts.push({ type: "text", value: value.slice(textStart, index) });
    }
    parts.push({ type: "markup", value: rawToken, parsed });
    index = tagEnd;
    textStart = index;
  }

  if (textStart < value.length) {
    parts.push({ type: "text", value: value.slice(textStart) });
  }

  return parts;
}

export function visibleInlineMarkupLabel(parsed: ParsedInlineMarkup): string {
  const visibleSemantics = parsed.semantics.filter((field) => !field.metadata);
  if (visibleSemantics.length === 0) {
    return parsed.shape === "closing" ? `/${parsed.fallback}` : parsed.fallback;
  }

  let label = visibleSemantics
    .map((field) => (field.value ? `${field.key}=${field.value}` : field.key))
    .join(" · ");

  if (parsed.kind === "ph") {
    label = `ph ${label}`;
  }
  if (parsed.shape === "closing") {
    label = `/${label}`;
  }

  return label;
}

export function resolveInlineMarkupChipTone(parsed: ParsedInlineMarkup): InlineMarkupChipTone {
  const visibleSemantics = parsed.semantics
    .filter((semantic) => !semantic.metadata)
    .map((semantic) => `${semantic.key}:${semantic.value ?? ""}`)
    .join("|");
  const signature = visibleSemantics || `${parsed.kind}:${parsed.fallback}`;
  const tones: InlineMarkupChipTone[] = [
    "yellow",
    "green",
    "teal",
    "blue",
    "indigo",
    "purple",
    "orange",
    "rose",
  ];

  let hash = 0;
  for (let index = 0; index < signature.length; index += 1) {
    hash = (hash * 31 + signature.charCodeAt(index)) >>> 0;
  }

  return tones[hash % tones.length];
}

export function serializeInlineMarkup(
  parsed: ParsedInlineMarkup,
  shape: ParsedInlineMarkup["shape"] = parsed.shape
): string {
  const payload = parsed.semantics.map(serializeField).join(";");
  const prefix = shape === "closing" ? "</" : "<";
  const suffix = shape === "self-closing" ? "/>" : ">";
  return `${prefix}${parsed.kind}:${payload}${suffix}`;
}

export function buildInlineMarkupPair(
  parsed: ParsedInlineMarkup
): { closing: string; opening: string } | null {
  if (parsed.shape === "self-closing") {
    return null;
  }

  return {
    closing: serializeInlineMarkup(parsed, "closing"),
    opening: serializeInlineMarkup(parsed, "opening"),
  };
}

function toKind(prefix: string): ParsedInlineMarkup["kind"] | null {
  if (prefix === "fmt" || prefix === "ph" || prefix === "code") {
    return prefix;
  }
  return null;
}

function parsePayload(payload: string): ParsedInlineField[] {
  if (!payload) {
    return [];
  }

  const fields: ParsedInlineField[] = [];
  for (const part of splitOnSemicolons(payload)) {
    const token = part.trim();
    if (!token) {
      continue;
    }
    const separator = findValueSeparator(token);
    if (separator < 0) {
      fields.push({ key: token, value: null, metadata: RESERVED_METADATA_KEYS.has(token) });
      continue;
    }

    const key = token.slice(0, separator).trim();
    if (!key) {
      continue;
    }

    const rawValue = token.slice(separator + 1).trim();
    fields.push({
      key,
      value: parseValue(rawValue),
      metadata: RESERVED_METADATA_KEYS.has(key),
    });
  }

  return fields;
}

function serializeField(field: ParsedInlineField): string {
  if (field.value === null) {
    return field.key;
  }
  return `${field.key}=${serializeValue(field.value)}`;
}

function serializeValue(value: string): string {
  if (requiresQuotedValue(value)) {
    return `"${escapeQuotedValue(value)}"`;
  }
  return value;
}

function splitOnSemicolons(payload: string): string[] {
  const out: string[] = [];
  let current = "";
  let inQuotes = false;
  let escaped = false;

  for (const char of payload) {
    if (inQuotes) {
      current += char;
      if (escaped) {
        escaped = false;
      } else if (char === "\\") {
        escaped = true;
      } else if (char === '"') {
        inQuotes = false;
      }
      continue;
    }

    if (char === '"') {
      inQuotes = true;
      current += char;
      continue;
    }

    if (char === ";") {
      out.push(current);
      current = "";
      continue;
    }

    current += char;
  }

  out.push(current);
  return out;
}

function findValueSeparator(token: string): number {
  let inQuotes = false;
  let escaped = false;

  for (let index = 0; index < token.length; index += 1) {
    const char = token[index];
    if (inQuotes) {
      if (escaped) {
        escaped = false;
      } else if (char === "\\") {
        escaped = true;
      } else if (char === '"') {
        inQuotes = false;
      }
      continue;
    }

    if (char === '"') {
      inQuotes = true;
      continue;
    }

    if (char === "=") {
      return index;
    }
  }

  return -1;
}

function parseValue(rawValue: string): string {
  if (rawValue.startsWith('"') && rawValue.endsWith('"') && rawValue.length >= 2) {
    return unescapeQuotedValue(rawValue.slice(1, -1));
  }
  return rawValue.replaceAll("\\;", ";").replaceAll("\\=", "=");
}

function requiresQuotedValue(value: string): boolean {
  return (
    value.length === 0 ||
    /\s/u.test(value) ||
    value.includes(";") ||
    value.includes("=") ||
    value.includes('"') ||
    value.includes("\\") ||
    value.includes("<") ||
    value.includes(">")
  );
}

function escapeQuotedValue(value: string): string {
  return value.replace(/([\\";=])/g, "\\$1");
}

function unescapeQuotedValue(value: string): string {
  let result = "";
  let escaped = false;

  for (const char of value) {
    if (escaped) {
      result += char;
      escaped = false;
      continue;
    }

    if (char === "\\") {
      escaped = true;
      continue;
    }

    result += char;
  }

  return result;
}

function findTagEnd(value: string, start: number): number {
  let inQuotes = false;
  let escaped = false;

  for (let index = start + 1; index < value.length; index += 1) {
    const char = value[index];
    if (inQuotes) {
      if (escaped) {
        escaped = false;
      } else if (char === "\\") {
        escaped = true;
      } else if (char === '"') {
        inQuotes = false;
      }
      continue;
    }

    if (char === '"') {
      inQuotes = true;
      continue;
    }

    if (char === ">") {
      return index + 1;
    }
  }

  return -1;
}

function lastNonWhitespaceIndex(value: string): number {
  for (let index = value.length - 1; index >= 0; index -= 1) {
    if (value[index].trim().length > 0) {
      return index;
    }
  }

  return -1;
}
