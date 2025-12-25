# Style Metadata Model: LLM Guidance for Multilingual Translation

This document defines the minimal metadata system for providing LLM guidance during translation. The system is designed to:

- Work across **all major languages**, including those with grammatical honorifics / speech levels
- Provide **LLM guidance only** (never used for conditional execution)
- Use **no scalars** and **no enum-like values**
- Use only facts a translator can infer from **intro + source text**
- Store interpersonal/relational facts in a **character registry**
- Keep per-utterance labels as **short, human-readable strings**
- **Snapshot style metadata with TM entries** when segments are confirmed

---

## Conceptual Framework

### Scene Register (Situational)

**"What kind of language fits this medium + setting + function?"**

Examples: board meeting vs private chat, court filing vs customer support email, narration vs dialogue, subtitles vs novel prose.

Scenes are **project-level entities** that can be assigned to any segment within the project. Multiple segments across different documents can share the same scene.

### Politeness Setting (Speech-Act Stance)

**"How is the speaker positioning themself toward the listener right now?"**

Examples: deferential, cordial-professional, intimate, blunt, coldly polite, sarcastically respectful.

This can change line-by-line → stored in **politeness** on the segment.

---

## TM Style Snapshots

> [!IMPORTANT]
> When a segment is **confirmed**, the style metadata is **snapshotted as strings** and saved together with the TM entry. This preserves the translation context for future TM matches.

**Snapshotted fields (stored as strings on the TM entry):**
- `speaker` - the speaker at the time of confirmation
- `listener` - the listener(s) at the time of confirmation
- `politeness` - the speech-act stance at the time of confirmation
- `sceneNotes` - the scene notes at the time of confirmation (copied from the assigned scene)
- `period` - the effective period at the time of confirmation

This snapshot approach ensures that:
1. TM entries carry their original style context for better matching
2. Changes to scenes or characters don't retroactively alter stored TM entries
3. The LLM can use the snapshotted context when presenting TM matches

---

## Domain Model Extensions

### Document (Additional Fields)

| Field | Type | Description |
|-------|------|-------------|
| `domain` | string | Topic/terminology label (e.g., "legal", "medical", "software") |
| `docIntro` | string | Brief translator-facing intro providing context |
| `defaultPeriod` | string, optional | Default period style hint (e.g., "contemporary spoken") |

### Scene (New Entity)

Scenes are **project-level** entities. They are not ordered and do not belong to a specific document. Any segment in the project can optionally reference a scene.

| Field | Type | Description |
|-------|------|-------------|
| `id` | UUID | Primary key |
| `projectId` | UUID | Reference to parent project |
| `name` | string | Human-readable scene name for selection UI |
| `sceneNotes` | string | Natural-language description carrying register/medium/setting constraints |
| `period` | string, optional | Scene-level period style hint |

**Scene Notes Template:**

> "Medium: ___. Setting: ___. Function: ___. Constraints: ___."

Examples:
- "Medium: spoken dialogue. Setting: corporate quarterly meeting with executives present. Function: professional discussion. Constraints: concise, no slang."
- "Medium: written. Setting: legal agreement. Function: contract clause. Constraints: precise, impersonal."
- "Medium: chat. Setting: private friend group. Function: casual coordination. Constraints: abbreviations OK."

### Segment/Utterance (Additional Fields)

| Field | Type | Description |
|-------|------|-------------|
| `sceneId` | UUID, optional | Optional reference to a scene in the same project |
| `speakerKey` | string | Character key/name of the speaker |
| `listenerKeys` | string[] | Character key(s) of the listener(s) |
| `politeness` | string, optional | Current speech-act stance |
| `period` | string, optional | Utterance-level period override |

### Translation Unit (TM Entry - Snapshotted Fields)

When a segment is confirmed and saved to TM, these style fields are **snapshotted as strings**:

| Field | Type | Description |
|-------|------|-------------|
| `speaker` | string, optional | Snapshotted speaker at confirmation |
| `listener` | string, optional | Snapshotted listener(s) at confirmation |
| `politeness` | string, optional | Snapshotted speech-act stance at confirmation |
| `sceneNotes` | string, optional | Snapshotted scene notes at confirmation |
| `period` | string, optional | Snapshotted effective period at confirmation |

---

## Character Registry (New Entities)

### Character

| Field | Type | Description |
|-------|------|-------------|
| `key` | string | Stable identifier (e.g., "yuna", "minho") |
| `displayName` | string | Human-readable display name |
| `bio` | string | Short biographical description |

### Relationship

| Field | Type | Description |
|-------|------|-------------|
| `fromCharacterKey` | string | Character key of the first party |
| `toCharacterKey` | string | Character key of the second party |
| `relationship` | string | **Single natural-language string** describing the relationship |

**Relationship String Examples:**

- "close friends since college; use informal speech privately"
- "coworkers; act formally during meetings"
- "manager → direct report; professional distance"
- "older sibling; teasing at home, respectful in public family gatherings"
- "teacher → student"
- "speaking to/about the monarch requires royal register"

> [!IMPORTANT]
> The `relationship` field is a **single natural-language string**, NOT an enum. There is no separate `type` or `scope` field—contextual information like "at work" goes directly in the relationship string.

---

## Period as a First-Class Style Hint

`period` is a **human-readable style hint** that tells the model what era's linguistic norms should be reflected.

**Examples:**
- "contemporary spoken"
- "1930s newspaper style"
- "late 19th century"
- "Late Joseon-era dialogue"
- "mythic/folktale voice, slightly archaic"

> [!NOTE]
> This matters because what counts as "formal" or "polite" can shift over time—for example, certain Korean sentence endings that were standard formal speech in one era may sound archaic today.

**Period Inheritance (Data-Level):**

```
effectivePeriod = segment.period → else scene.period → else document.defaultPeriod
```

---

## Writing Style Fields

### Politeness (Segment-Level)

Write the **stance**, not the linguistic mechanism.

**Good Examples:**
- "public-professional respect; careful wording"
- "intimate, casual teasing"
- "coldly polite; hostility under a formal veneer"
- "deferential upward-speaking; avoids directness"
- "blunt and familiar; low deference"
- "ceremonial deference"

**Avoid (These Are Realizations):**
- "하십시오체", "desu/masu", "use vous", "use aap"

### Scene Notes (Scene-Level)

Include:
- **Medium** (spoken/written/chat/subtitles/narration)
- **Setting** (public/private; workplace/court/home)
- **Function/genre** (meeting talk, contract clause, support email, banter)
- **Constraints** (brevity, no slang, poetic cadence, etc.)

---

## Cross-Language Coverage

This system provides **intent + context**, not language-specific instructions:

| Language Type | How It Works |
|--------------|--------------|
| **Speech-level languages** (Korean/Japanese/Javanese) | Model chooses appropriate endings/lexicon from politeness + scene context |
| **Honorific lexicon / royal registers** (Tibetan, Thai, Khmer) | sceneNotes and relationship strings mention "royal context" when inferable |
| **T/V languages** (French/German/Spanish/Russian) | politeness + scene naturally leads to "vous/Sie/usted/vy" |
| **English** | politeness becomes modality/indirectness/word choice |

---

## Referent Honorification

Some languages require special forms for third parties. This is handled **without** adding a per-segment "referent style" field:

- The character registry relationship strings provide social facts  
  (e.g., "grandmother is highly respected"; "employee speaks humbly about own team to client")
- The scene/segment style hints provide the current politeness frame

If a line is genuinely ambiguous about *who* is being referred to, solve that upstream (script annotation) or use a translator note.

---

## Database Schema

```sql
-- Scene table (project-level, no ordering)
CREATE TABLE scenes (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    scene_notes TEXT,
    period VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Document extensions
ALTER TABLE documents ADD COLUMN domain VARCHAR(255);
ALTER TABLE documents ADD COLUMN doc_intro TEXT;
ALTER TABLE documents ADD COLUMN default_period VARCHAR(255);

-- Segment extensions (scene reference is optional, must be in same project)
ALTER TABLE segments ADD COLUMN scene_id UUID REFERENCES scenes(id);
ALTER TABLE segments ADD COLUMN speaker_key VARCHAR(255);
ALTER TABLE segments ADD COLUMN listener_keys TEXT;  -- JSON array or separate join table
ALTER TABLE segments ADD COLUMN politeness VARCHAR(512);
ALTER TABLE segments ADD COLUMN period VARCHAR(255);

-- Character registry (project-level)
CREATE TABLE characters (
    key VARCHAR(255) PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    display_name VARCHAR(255) NOT NULL,
    bio TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Relationships
CREATE TABLE character_relationships (
    id UUID PRIMARY KEY,
    from_character_key VARCHAR(255) NOT NULL REFERENCES characters(key) ON DELETE CASCADE,
    to_character_key VARCHAR(255) NOT NULL REFERENCES characters(key) ON DELETE CASCADE,
    relationship TEXT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(from_character_key, to_character_key)
);

-- TM entry style snapshots (added to translation_units table)
ALTER TABLE translation_units ADD COLUMN speaker VARCHAR(255);
ALTER TABLE translation_units ADD COLUMN listener VARCHAR(512);
ALTER TABLE translation_units ADD COLUMN politeness VARCHAR(512);
ALTER TABLE translation_units ADD COLUMN scene_notes TEXT;
ALTER TABLE translation_units ADD COLUMN period VARCHAR(255);
```

---

## Worked Example: Close Friends Using Formal Speech at Work

**Relationships:**
- yuna → minho: "close friends since college; casual speech off-hours"
- yuna → minho: "coworkers; use professional speech in meetings"

**Scene (project-level):**
- name: "Q4 Board Meeting"
- sceneNotes: "Medium: spoken dialogue. Setting: quarterly corporate meeting with executives present. Function: professional discussion. Constraints: concise, no slang."
- period: "contemporary"

**Segment:**
- speaker: yuna
- listener: minho
- sceneId: (references "Q4 Board Meeting" scene)
- politeness: "public-professional respect, even between close colleagues"

**On Confirm → TM Entry Snapshot:**
- speaker: "yuna"
- listener: "minho"
- politeness: "public-professional respect, even between close colleagues"
- sceneNotes: "Medium: spoken dialogue. Setting: quarterly corporate meeting..."
- period: "contemporary"

This snapshot is stored with the TM entry and used for future match context.

---

## Translator-Inferable Rule (Guardrail)

Only store labels a translator can infer from:
- Intro + reading the source text
- Obvious scene cues
- Known character notes

**Do NOT store:**
- Hidden sociological models
- Numeric "distance" values
- Rank scales
