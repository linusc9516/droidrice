.preset_info.title="MochaBridge12" |
.preset_root.viewgroup_items |= (
  if .[-1].text_expression != "$si(screen)$" then error("Wrong probe source") else
    map(del(.internal_events)) |
    .[-1].text_expression="PAGE  $br(mocha, page)$" |
    .[-1].text_size=48
  end
)
