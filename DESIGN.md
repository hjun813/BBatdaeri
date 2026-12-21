# Bbattery (빳대리) Design System

## 1. Visual Direction & Mode
- **Mode**: **Operate** (task-focused commuter & leisure planner with interactive split-map, AI chat workspace, and monthly calendar records).
- **Aesthetic**: Toss-inspired Korean minimal hierarchy — crisp white cards over soft warm-neutral canvas (`#F7F8F6`), generous whitespace, and a calm signature forest-green brand tone (`#0F6B46`).
- **Personality**: Warm, practical after-work companion ("지친 퇴근길, 나를 채우는 작은 충전소"). Energy state is communicated immediately through the signature battery gauge and semantic battery tones.

---

## 2. Color Tokens (`frontend/src/style.css`)

| Role | Token | Value | Usage |
| --- | --- | --- | --- |
| App Canvas | `--bg` | `#F7F8F6` | Page background, subtle surfaces |
| Primary Surface | `--surface` | `#FFFFFF` | Cards, panels, floating drawers |
| Subtle Surface | `--surface-subtle` | `#F2F4F2` | Segmented control tracks, subtle chips |
| Hover Surface | `--surface-hover` | `#F2F4F6` | Button/tab hover states |
| Border | `--border` | `#EAECE8` | Default 1px card and input borders |
| Strong Border | `--border-strong` | `#DCE0DA` | Emphasized dividers, hover borders |
| Brand Primary | `--primary` | `#0F6B46` | Primary CTA, active states, route markers |
| Brand Hover | `--primary-hover` | `#0B5537` | Primary button hover |
| Brand Soft Tint | `--accent-soft` | `#E9F6F0` | Active chip backgrounds, status pills, icon badges |
| Text Primary | `--text-primary` | `#191F28` | Headings, primary copy |
| Text Secondary | `--text-secondary` | `#4E5968` | Descriptions, metadata, inactive tabs |
| Text Muted | `--text-muted` | `#5E6B78` | Hints, timestamps, placeholders (WCAG AA ≥ 4.5:1 on all light surfaces) |
| Battery High | `--battery-high` | `#10B981` | 80–100% energy (여유), completed check-ins |
| Battery Mid | `--battery-mid` | `#F59E0B` | 40–79% energy (보통), star ratings |
| Battery Low | `--battery-low` | `#EF4444` | 0–39% energy (방전 직전), danger actions |

---

## 3. Typography
- **Font Stack**: `"Pretendard Variable", Pretendard, -apple-system, BlinkMacSystemFont, "Noto Sans KR", sans-serif`
- **Minimum Functional Text Floor**: `11px` (never use sub-11px for labels, badges, or interactive controls).
- **Scale & Hierarchy**:
  - Page `h1`: `22px–26px`, weight `800`, tracking `-0.03em`
  - Section `h2` (`.mt-section-head h2`): `18px`, weight `800`, tracking `-0.025em` (≥ 1.25× step over `h3`)
  - Card `h3`: `14px–15.5px`, weight `700`
  - Body / Controls: `13px–14px`, line-height `1.5–1.55`
  - Metadata / Hints: `11.5px–12.5px`, weight `500–600`

---

## 4. Layout, Radii & Elevation
- **Radii**:
  - Cards: `--radius-card` (`20px`) or `14px–16px` for inner panels/thumbnails
  - Inputs & Buttons: `--radius-md` (`12px`) / `10px`
  - Chips, Badges, Filter Pills: `--radius-pill` (`9999px`)
- **Elevation**: Prefer crisp `1px solid var(--border)` for resting cards and reserve `--shadow-popover` (`0 10px 28px rgba(25, 31, 40, 0.1)`) for floating map popovers and drawers.
- **Horizontal Shelves (`.mt-shelf`)**: Bleed cleanly to panel edges with symmetrical `22px` horizontal padding and `scroll-padding-inline: 22px` so cards never clip awkwardly against container edges.

---

## 5. Components & Interaction Patterns
- **Filters & Conditions (`Options.vue`, `Home.vue`)**: Use selectable pill chips (`.opt-chip-group`) and segmented controls (`.opt-seg-group`) rather than raw native `<select>` dropdowns.
- **Motion**: Smooth exponential ease-out (`cubic-bezier(0.22, 1, 0.36, 1)`) for micro-interactions and typing indicators; avoid dated bounce/elastic easing.
- **Icons**: `lucide-vue-next` with consistent stroke weight (`1.8–2.2`); reserve custom mascot illustrations (`/images/bb_mascot/*.png`) for brand moments (battery strip, loading, AI agent).
- **Records & Lifecycle**: Only `CONFIRMED` and `COMPLETED` plans appear in Monthly Recharge Records (`Records.vue`). Confirmed courses display a green-tinted status card in `Detail.vue` with one-click completion and 5-star check-in.
