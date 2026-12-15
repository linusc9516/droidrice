.preset_info.title="MochaScroll10" |
.preset_root.viewgroup_items |= (
  .[-1].internal_animations as $scroll |
  if $scroll == [{"type":"SCROLL","center":"FIRST","speed":220}] and length==8 then
    [.[0]] + (.[1:7] | map(.internal_animations=$scroll))
  else error("Unexpected animation or layers") end
)
