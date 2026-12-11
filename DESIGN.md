# Punto8 Movil — Design direction

## Visual reference
Premium modern Mexican retail POS. Bright, confident, tactile and exceptionally legible. Never use a dark overall theme.

## Palette
- Navy #10213A for brand and hierarchy
- Royal blue #2563EB for primary actions
- Vivid orange #F97316 for checkout and emphasis
- White surfaces on a cool near-white #F3F6FB canvas
- Green for success, red only for destructive/critical states

## UI principles
- Android-native Jetpack Compose, Material 3 components customized into a coherent design system.
- Strong hierarchy, generous but controlled spacing, consistent 16–22dp corner radii.
- No oversized controls, no stretched buttons, no cramped forms, no tiny touch targets.
- POS screen prioritizes product search, category filters, cart visibility, total, and a prominent checkout action.
- Dashboard prioritizes today's sales, cash status, low-stock alerts, and quick actions.
- Responsive layouts for compact phones, large phones, tablets and landscape. On wider screens use a two-pane POS layout rather than scaling phone UI.
- Empty, loading, error, success and offline states must be intentionally designed.
- Accessible contrast, scalable typography, content descriptions and 48dp minimum touch targets.

## Motion
Use motion only when it clarifies hierarchy or confirms an action. Prefer short, purposeful transitions; never animate every card or every list row on every recomposition. Motion must remain interruptible and performant on mid-range Android devices.

## Required visual QA
Capture screenshots for dashboard, POS empty/cart/checkout, product list/add/edit, inventory, cash open/close, sales history and settings at compact phone, large phone, tablet and landscape sizes. Fix clipping, layout shifts, keyboard overlap and excessive scrolling before considering the UI finished.
