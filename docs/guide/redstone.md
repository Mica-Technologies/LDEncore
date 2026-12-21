# DMX to redstone

The **DMX-Redstone Interface** turns **one DMX channel** into a redstone signal, so a lighting
cue can drive redstone lamps, pistons, doors or anything else redstone can switch.

## Using it

1. Run DMX cable to the interface.
2. Right-click it and set its **DMX address**: the channel it listens to.
3. Take redstone from any side.

The signal strength follows the channel's value:

| DMX value | Redstone strength |
|---|---|
| 0 | 0 (off) |
| about 17 | 1 |
| 128 | 7 |
| 255 | 15 (full) |

Each step of strength is about 17 DMX values (`strength = value × 15 ÷ 255`, rounded down).

## Ideas

- Put house lights on a desk fader: redstone lamps all round the auditorium that switch on when
  it comes up.
- Fly scenery: a cue that fires a piston.
- A cue that opens the stage doors.

As with any receiver, if the interface's DMX is cut off it drops to 0.

## Lights without a console

The other way round, redstone can switch lights directly, with no DMX at all. An LED fixture in
**Auto** that no lighting desk reaches is an ordinary lamp: right-click it until it says
**Redstone**, and it is on while it, or any segment of its run, has a redstone signal, and off
otherwise. A lever or a daylight sensor works for a room with no lighting desk. In **Auto**, a redstone signal also brings a fixture or a moving head up to room light. See
[LED fixtures and room light](led-fixtures.md#modes).
