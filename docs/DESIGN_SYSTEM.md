# Design system

**Idea: a light table.** Files lie on a softly lit surface and the tools are glass laid over them. The chrome stays neutral, so the only strong colour on screen comes from the files.

- **Colour.** Each family has one hue: PDF red, documents blue, sheets green, slides orange, pictures violet, video pink, sound teal, archives ochre, code slate. Themes change the surface, ink and accent, never the meaning of those hues. 20 palettes in `app/.../design/Themes.kt`.
- **Type.** Instrument Sans in two widths: normal for reading, condensed for file extensions and titles. JetBrains Mono for code and formulas.
- **Shape.** File tiles have one softer top-right corner, like a turned page. Glass is always a capsule or a large radius.
- **Liquid glass.** Floating bars bend, frost and tint what is behind them and catch light on the rim. One value from 0 to 100 in Settings drives refraction, blur, tint and rim together; blur can be set apart. Below Android 13 the bend is left out, and with glass off surfaces are solid.
- **Motion.** Springs, not fades, for anything touched. One amount in Settings scales it, and Android's reduced-motion setting wins.
- **Haptics.** Four groups (moving around, editing, files, alerts), each with its own switch, in three strengths. Snaps, limits and finished work have distinct patterns.

The five approved screens are in `docs/design/`.
