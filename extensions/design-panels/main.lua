-- Panels: tidy cards on black with everything in view. This is the one that feels most like the PC.

local d = tntron.design

local function panel(t)
    t.color, t.border, t.radius = "panel", "line", 14
    return t
end

local function player()
    return d.scroll(panel{ weight = 1, bottom = 14, glow = true,
        d.row{ arrange = "between", pad = { 16, 6, 8, 2 },
            d.text{ text = "From {folder}", font = "body", size = 14, weight = 1, color = "muted" }, d.icon{ id = "queue" } },
        d.cover{ shape = "square", radius = 8, pad = { 16, 0, 16, 0 }, style = "card" },
        d.row{ pad = { 16, 12, 8, 0 }, d.title{ size = 22, sub = 14, weight = 1 }, d.icon{ id = "like" } },
        d.seek{ style = "line", pad = { 16, 6, 16, 0 } },
        d.time{ size = 13, pad = { 16, 0, 16, 2 } },
        d.buttons{ style = "round", size = 64, pad = { 14, 2, 14, 12 }, "shuffle", "prev", "play", "next", "repeat" },
        d.volume{ when = "pc", style = "icon", pad = { 0, 0, 0, 12 } },
        d.row{ arrange = "between", pad = { 16, 0, 8, 0 }, d.device{}, d.buttons{ gap = 2, "lyrics", "sleep", "loop" } } })
end

local function library()
    return
        d.column(panel{ pad = { 0, 10, 0, 12 },
            d.row{ pad = { 14, 0, 14, 10 }, gap = 10, d.mark{ size = 28 }, d.text{ text = "tntron", size = 18, weight = 1 }, d.device{} },
            d.search{} }),
        d.scroll(panel{ weight = 1, top = 10,
            d.text{ text = "Playlists", size = 15, pad = { 16, 0, 16, 6 } },
            d.folders{ style = "pairs" },
            d.space{ height = 12 },
            d.songs{ of = "folder", name = true } })
end

local function sound()
    return d.scroll(panel{ weight = 1, top = 8,
        d.heading{ text = "Sound" },
        d.presets{},
        d.eq{ tall = 170, pad = { 0, 18, 0, 16 } },
        d.slider{ what = "speed" },
        d.slider{ what = "pitch", pad = { 0, 10, 0, 0 } },
        d.slider{ what = "spatial", pad = { 0, 10, 0, 0 } } })
end

local function settings()
    return d.scroll(panel{ weight = 1, top = 8,
        d.heading{ text = "Settings" },
        d.themes{ pad = { 0, 0, 0, 16 } },
        d.functions{ columns = 2 },
        d.settings{} })
end

local function page(id, label, icon, ...)
    local col = { pad = { 8, 0, 8, 0 }, gap = 7 }
    for _, b in ipairs({ ... }) do col[#col + 1] = b end
    col = d.column(col)
    col.weight = 1
    local whole = id == "now" and d.column{ col, d.nav{} } or d.column{ col, d.space{ height = 7 }, d.mini{}, d.nav{} }
    return d.page{ id = id, label = label, icon = icon, whole }
end

function on_load()
    tntron.designs.register{
        slug = "panels",
        label = "Panels",
        about = "Tidy panels with everything in view, closest to the PC.",
        skin = { family = "panels" },

        phone = { pages = {
            page("now", "Player", "play", player()),
            page("lib", "Library", "folder", library()),
            page("sound", "Sound", "sliders", sound()),
            page("set", "Settings", "gear", settings()),
        } },

        tablet = {
            frame = d.row{
                d.slot{ weight = 1, height = "100%" },
                d.column{ width = 420, height = "100%", safe = true, pad = { 0, 0, 10, 12 }, player() } },
            pages = {
                d.page{ id = "now", label = "Up next", icon = "queue", d.column{ pad = { 8, 0, 8, 0 },
                    d.scroll(panel{ weight = 1, top = 8, d.songs{ of = "folder", name = true } }), d.nav{} } },
            },
        },
    }
end
