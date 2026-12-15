#!/bin/sh
set -eu
name=${1:-MochaCards06}
case "$name" in *[!a-zA-Z0-9]*) exit 1;; esac
out="$PWD/output/$name.klwp"
test ! -e "$out"
dir=$(mktemp -d output/cards.XXXXXX)
unzip -q reference/MochaTouch05.klwp -d "$dir"
jq --arg name "$name" --slurpfile config config.json '
$config[0] as $c | $c.layout as $l | $c.palette as $p |
.preset_root.viewgroup_items[0] as $ref |
def rect($x;$y;$w;$h;$r;$color):
  $ref | del(.internal_events) |
  .position_offset_x=$x | .position_offset_y=$y |
  .shape_width=$w | .shape_height=$h | .shape_corners=$r | .paint_color=$color;
[$l.mediaHeight,$l.calendarHeight,$l.todoHeight] as $hs |
($l.offsetY - (($hs|add)+2*$l.gap)/2) as $top |
.preset_info.title=$name |
.preset_root.viewgroup_items=[
  rect(0;0;$c.canvas.width;$c.canvas.height;0;$p.crust),
  (range(3) as $i | $hs[$i] as $h |
   ($top+($hs[:$i]|add // 0)+$i*$l.gap+$h/2) as $y |
   (rect(0;$y;$l.width;$h;$l.radius;$p.base) |
    if $i==1 then .internal_events=$ref.internal_events else . end),
   rect(0;($y-$h/2+$l.padding);64;6;3;[$p.mauve,$p.sapphire,$p.lavender][$i]))
]' "$dir/preset.json" > "$dir/generated"
mv "$dir/generated" "$dir/preset.json"
(cd "$dir" && zip -q "$out" preset.json preset_thumb_*.jpg)
unzip -tq "$out"
unzip -p "$out" preset.json | jq -e '.preset_root.viewgroup_items | length==7 and .[3].internal_events[0].kustom_action=="ADVANCED_EDITOR"'
