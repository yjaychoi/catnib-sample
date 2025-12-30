# Catnib Design Philosophy

> **The VS Code for Computer-Aided Translation**
>
> A professional translation environment built on VS Code's design principles with a Monokai-inspired color palette.

---

## Core Vision

Catnib aims to be for translators what VS Code is for developers: a **calm, consistent, and highly customizable workbench** that gets out of the way and lets professionals focus on their craft. The UI should feel like a workspace, not a web app—dense, purposeful, and governed by clear rules.

---

## Foundational Principles

### 1. Quiet Chrome, Loud Content

The UI shell (Activity Bar, Sidebars, Tabs, Status Bar) is a **neutral frame** around the real work: the translation segments. Chrome should be subdued and predictable so the user's attention stays on the source and target text.

- **Shell surfaces**: Flat, minimal elevation, thin separators
- **Content area**: Calm background, clear focus states
- **Rule**: Side content (TM matches, terminology) never looks more "designed" than the active segment

### 2. Color is for Meaning, Not Decoration

Every color in the UI must have a **semantic purpose**. Colors are signals—not branding paint, not visual flair.

```
┌─────────────────────────────────────────────────────────────────┐
│ SEMANTIC COLOR USAGE                                            │
├─────────────────────────────────────────────────────────────────┤
│ Primary (Yellow/Brown)  → Focus, selection, primary actions     │
│ Green                   → Success: Confirmed, approved, ≥85%    │
│ Orange                  → Warning: Draft, fuzzy match (<85%)    │
│ Blue                    → Highlight: Tags                       │
│ Pink/Accent             → Reserved: Future semantic use         │
│ Purple                  → Highlight: Terms                      │
│ Neutral grays           → Everything else                       │
└─────────────────────────────────────────────────────────────────┘
```

> [!IMPORTANT]
> If a color means multiple things, the UI loses its grammar. Each semantic group gets **one** color role.

### 3. High Density, Low Noise

Translation is an information-dense task. Unlike consumer apps, Catnib should pack in more information—but do so through **hierarchy and rhythm**, not decoration.

- Consistent typography scale
- Uniform spacing/padding
- Hierarchy via contrast and grouping, not size inflation
- Faded non-active rows, immediate visibility on hover

### 4. One Component Language

Every UI element must belong to the same "family." Mixing component systems (SaaS cards + IDE flat panes + mobile chips) creates visual noise.

| Aspect | Rule |
|--------|------|
| **Surfaces** | IDE-flat everywhere. No elevated cards in sidebars. |
| **Border radius** | Minimal (`4px` / Tailwind `rounded` for all elements) |
| **Shadows** | Reserved for dropdowns/modals only |
| **Border weight** | `1px` consistently |
| **Spacing** | 4px grid system |

### 5. Focus is Subtle, Not Alarming

Active segments should feel **focused**, not **in error**. VS Code uses thin highlights and subtle accents—not thick warning-colored boxes.

**Active segment treatment:**
- Subtle background tint (3–5% primary color mix)
- Left accent strip via `box-shadow: inset 2px 0 0 0 var(--c-primary)`
- No thick borders that shift layout

> [!CAUTION]
> Thick colored borders read as "error" or "urgent action required." Reserve these for actual problems.

---

## Theme Philosophy

### Dark Mode (Default)

Faithful to the **Monokai** aesthetic with a **center-darker gradient**: background gets progressively darker toward the central editor canvas, maximizing contrast for the main work area.

```
Background Gradient (outer → inner):
Activity Bar:  #272822   (Lightest - outermost shell)
Chrome:        #232419   (Slightly darker - headers/tabs)
Sidebar:       #1e1f1c   (Darker - navigation panels)
Canvas:        #1a1b17   (DARKEST - center editor)

Accents:
Primary:       #e6db74   (Monokai Yellow)
Green:         #a6e22e   (Monokai Green)
Blue:          #66d9ef   (Monokai Blue)
Pink:          #f92672   (Monokai Pink)
Orange:        #fd971f   (Monokai Orange)
Purple:        #ae81ff   (Monokai Purple)
Text:          #f8f8f2   (Monokai Foreground)
```

### Light Mode

Adapted for readability with a **center-lighter gradient**: background gets progressively lighter toward the central editor canvas (pure white), maximizing contrast for dark text.

```
Background Gradient (outer → inner):
Activity Bar:  #f4f2eb   (Darker cream - outermost shell)
Chrome:        #e8e5db   (Slightly lighter - headers/tabs)
Sidebar:       #f4f2eb   (Light cream - navigation panels)
Canvas:        #ffffff   (WHITE - center editor, maximum contrast)

Accents (darker for readability on light backgrounds):
Primary:       #c67b46   (Cat Brown – brand identity)
Green:         #6ea306   (Darker for contrast)
Blue:          #008ba3   (Darker cyan)
Pink:          #c41b58   (Darker magenta)
Orange:        #e68a19   (Darker orange)
Purple:        #7c5dba   (Darker violet)
Text:          #2f2327   (Dark warm gray)
```

> [!NOTE]
> The primary accent differs by mode: **Monokai Yellow** in dark, **Cat Brown** in light. This maintains readability while establishing brand presence.

---

## Layout Structure

```
┌───────────────────────────────────────────────────────────────────────┐
│                              Header (35px)                            │
├─────┬──────────┬───────────────────────────────────────┬──────────────┤
│     │          │                                       │              │
│  A  │   Left   │           Editor Canvas               │    Right     │
│  c  │  Sidebar │    (Segments / TM Entries / Grid)     │   Sidebar    │
│  t  │  (resiz- │                                       │   (resiz-    │
│  i  │   able)  │                                       │    able)     │
│  v  │          ├───────────────────────────────────────┤              │
│  i  │          │       Bottom Panel (resizable)        │              │
│  t  │          │      (Comments / QA / Preview)        │              │
│  y  │          │                                       │              │
├─────┴──────────┴───────────────────────────────────────┴──────────────┤
│                           Status Bar (24px)                           │
└───────────────────────────────────────────────────────────────────────┘
```

### Region Roles

| Region | Purpose | Behavior |
|--------|---------|----------|
| **Activity Bar** | Mode switching (Explorer, Strings, TM) | Always visible, 50px fixed |
| **Left Sidebar** | Contextual navigation (files, segments, TMs) | Collapsible, resizable (default ~224px) |
| **Editor Canvas** | Primary work area | Scrollable, fills remaining space |
| **Right Sidebar** | Suggestions (TM matches, terminology) | Collapsible, resizable (default ~256px) |
| **Bottom Panel** | Context (comments, QA, preview) | Collapsible, resizable (default ~192px) |
| **Status Bar** | Document state, sync status, metrics | Always visible, 24px fixed |

---

## Component Specifications

### Focus/Selection States

```css
/* Active segment - subtle, not alarming */
.active-segment {
  background-color: color-mix(in srgb, var(--c-primary) 8%, var(--c-canvas));
  box-shadow: inset 2px 0 0 0 var(--c-primary);
  border: none;
}

/* Sidebar selected item */
.sidebar-selected {
  background-color: color-mix(in srgb, var(--c-primary) 12%, var(--c-sidebar));
}
```

### Typography

Catnib uses **OS-native system fonts** for a native look that matches the user's operating system:

| Stack | Fonts by OS | Usage |
|-------|-------------|-------|
| **System UI** | macOS: SF Pro, Windows: Segoe UI, Linux: Ubuntu/Cantarell | UI text, labels, segment content |
| **System Mono** | macOS: SF Mono/Menlo, Windows: Consolas, Linux: Liberation Mono | IDs, tags, code snippets |

**CSS Font Stacks:**

```css
/* Variable (display) */
font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;

/* Monospace (mono) */
font-family: ui-monospace, SFMono-Regular, "SF Mono", Menlo, Consolas, "Liberation Mono", monospace;
```

| Element | Font Stack | Size | Weight |
|---------|------------|------|--------|
| UI text | System UI | 14px | 400 |
| UI labels | System UI | 11px | 700, uppercase |
| Code/Tags | System Mono | 12px | 400 |
| Segment text | System UI | 14px | 400 |

> [!TIP]
> Using system fonts eliminates external font loading, improves performance, and ensures text renders with the native look users expect from their OS.

### Match Score Colors

Consistent color coding for TM match quality:

| Range | Color | Token |
|-------|-------|-------|
| 100% (ICE/Exact) | Green | `--c-green` |
| 85–99% (Fuzzy High) | Green | `--c-green` |
| 75–84% (Fuzzy Mid) | Orange | `--c-orange` |
| < 75% (Fuzzy Low) | Muted | `--c-text-muted` |

> [!NOTE]
> Threshold at 85% is inclusive for green. Matches at exactly 85% display as green.

### Status Indicators

| State | Icon | Color |
|-------|------|-------|
| Confirmed/Translated | `check_circle` | Green |
| Draft/In Progress | `edit` | Orange |
| Untranslated/Empty | `circle` (outline) | Muted |
| Error/QA Fail | `error` | Pink |

---

## Interaction Behaviors

### Hover Feedback

Three tiers of hover intensity:

```css
.hover-surface:hover        { opacity: 0.05 overlay }  /* List items, tabs */
.hover-surface-strong:hover { opacity: 0.10 overlay }  /* Buttons, actions */
.hover-statusbar:hover      { opacity: 0.20 overlay }  /* Status bar (dark bg) */
```

### Faded Rows

Non-active segments are de-emphasized to draw focus:

```css
.row-faded {
  opacity: 0.6;
  /* transition: opacity 0.15s ease; -- DEPRECATED: removed in favor of instant pop in/out */
}
.row-faded:hover {
  opacity: 1;
}
```

### Keyboard Shortcuts

Primary actions should be keyboard-first:

| Action | Shortcut |
|--------|----------|
| Confirm segment | `Ctrl+Enter` |
| Copy source | `Ctrl+Shift+C` |
| Next segment | `Ctrl+↓` |
| Previous segment | `Ctrl+↑` |
| Insert TM match 1 | `Ctrl+1` |

---

## Anti-Patterns to Avoid

Based on iterative design feedback, the following patterns break the VS Code-like coherence:

### ❌ Don't: Multiple Loud Elements

```
Bad:  Active segment border (thick orange)
    + Big orange confirm button
    + Orange status bar
    + Orange score chips
    = Visual chaos
```

### ❌ Don't: Semantic Color Collision

```
Bad:  Orange = selection state
    + Orange = confirm action
    + Orange = warning/draft status
    = "What does orange mean?"
```

### ❌ Don't: Mixed Component Systems

```
Bad:  IDE-flat shell
    + SaaS elevated cards in sidebar
    + Mobile-style chips
    = "Assembled, not designed"
```

### ❌ Don't: Error-Like Focus States

```
Bad:  Thick orange border on active segment
    = Looks like validation error
    = User anxiety instead of focus
```

---

## Customization Philosophy

Following VS Code's lead, Catnib treats customization as first-class:

1. **Theme switching** is instant and complete (all tokens update)
2. **Layout customization**: Panels can be collapsed, resized, rearranged
3. **Density modes**: Compact vs comfortable spacing options
4. **Font customization**: UI and editor font independently configurable
5. **Workbench color overrides**: Power users can adjust individual tokens

---

## Design Token Structure

All UI colors flow from CSS custom properties:

```css
:root {
  /* Surfaces */
  --c-app, --c-activity, --c-chrome, --c-sidebar, --c-canvas, --c-card, --c-input
  
  /* Text */
  --c-text, --c-text-secondary, --c-text-muted, --c-text-on-primary
  
  /* Semantic */
  --c-primary, --c-green, --c-orange, --c-blue, --c-pink, --c-purple
  
  /* Borders */
  --c-border, --c-border-strong, --c-border-active
  
  /* Selection */
  --c-selection, --c-selection-text
}
```

The `.dark` class overrides all tokens for dark mode, ensuring a single source of truth.

---

## Summary

1. **Be VS Code, not a web app** — flat surfaces, resizable panels, keyboard-first
2. **Colors have jobs** — each semantic purpose gets one color
3. **Focus is calm** — subtle tints and accents, not thick warning borders
4. **Density is intentional** — lots of info, zero noise
5. **One visual language** — no mixing SaaS cards with IDE panes
6. **Monokai identity** — vibrant accents on dark, adapted accents on light

> The goal: a translator opens Catnib and immediately knows how to navigate, where to focus, and what each color means—without reading a manual.
