-- Disc: one wheel for everything. Turn it to move through the song, your folders,
-- the sound or the settings. What it is on right now stands above it in big narrow letters.

local d = tntron.design

local function page(id, label, icon, mode)
    return d.page{ id = id, label = label, icon = icon, d.column{
        d.nav{},
        d.above{ mode = mode, weight = 1, pad = { 20, 6, 14, 4 }, size = 86,
            "like", "shuffle", "repeat", "loop", "lyrics", "sleep" },
        d.disc{ mode = mode, height = "65%" } } }
end

local function side(id, label, icon, mode)
    return d.page{ id = id, label = label, icon = icon, d.column{ pad = { 16, 8, 0, 0 },
        d.nav{},
        d.above{ mode = mode, weight = 1, pad = { 20, 10, 14, 4 }, size = 116,
            "like", "shuffle", "repeat", "loop", "lyrics", "sleep" },
        d.scroll{ height = "38%", when = "music", d.folders{ style = "names", pad = { 20, 0, 12, 0 } } } } }
end

function on_load()
    tntron.designs.register{
        slug = "disc",
        label = "Disc",
        about = "One big disc you turn for the song, your folders and the sound.",
        skin = { family = "disc" },

        phone = { pages = {
            page("now", "Song", "play", "song"),
            page("lib", "Folders", "folder", "folders"),
            page("sound", "Sound", "sliders", "sound"),
            page("set", "Settings", "gear", "settings"),
        } },

        tablet = {
            frame = d.row{
                d.slot{ width = "40%", height = "100%" },
                d.disc{ mode = "auto", weight = 1, height = "100%", pad = { 0, 44, 0, 0 } } },
            pages = {
                side("now", "Song", "play", "song"),
                side("lib", "Folders", "folder", "folders"),
                side("sound", "Sound", "sliders", "sound"),
                side("set", "Settings", "gear", "settings"),
            },
        },
    }
end
