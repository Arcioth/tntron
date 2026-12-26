-- Pixel: the picture is the player. It falls apart like the logo while the song plays,
-- and a finger across it moves through the song. Everything else is keys the size of a thumb.

local d = tntron.design

local function transport(height)
    return d.keys{ columns = 4, tall = height,
        "prev", { id = "play", span = 2, hot = true }, "next",
        "like", "shuffle", "lyrics", "device" }
end

local function sound(tall)
    return d.scroll{ weight = 1, bottom = 20,
        d.heading{ text = "Sound" },
        d.eq{ tall = tall },
        d.space{ height = 10 },
        d.presets{ tall = 56 },
        d.slider{ what = "speed", pad = { 0, 14, 0, 0 } },
        d.slider{ what = "pitch", pad = { 0, 16, 0, 0 } },
        d.slider{ what = "spatial", pad = { 0, 16, 0, 0 } },
        d.space{ height = 20 },
        d.keys{ columns = 3, tall = 72, "repeat", "loop", "sleep" } }
end

local setup = d.scroll{ weight = 1, bottom = 0,
    d.heading{ text = "Setup" },
    d.functions{ columns = 3, tall = 88 },
    d.settings{} }

function on_load()
    tntron.designs.register{
        slug = "pixel",
        label = "Pixel",
        about = "A picture you can rub, and keys the size of a thumb.",
        skin = { family = "pixel" },

        phone = { pages = {
            d.page{ id = "now", label = "Song", icon = "play", edge = true, d.column{
                d.picture{ weight = 1 },
                d.title{ height = 79, pad = { 16, 8, 12, 0 }, size = 52, sub = 15, lyrics = true },
                d.time{ size = 24, pad = { 16, 0, 16, 9 } },
                transport(88),
                d.nav{} } },
            d.page{ id = "lib", label = "Folders", icon = "folder", d.column{
                d.heading{ text = "Folders", "queue", "search" },
                d.scroll{ weight = 1, bottom = 0, d.folders{ style = "dots" } },
                d.mini{},
                d.nav{} } },
            d.page{ id = "sound", label = "Sound", icon = "sliders", d.column{ sound(262), d.nav{} } },
            d.page{ id = "set", label = "Setup", icon = "gear", d.column{ setup, d.mini{}, d.nav{} } },
        } },

        -- The picture stays on the left, the pages change on the right.
        tablet = {
            frame = d.row{
                d.picture{ width = "60%", height = "100%" },
                d.slot{ weight = 1, height = "100%", mini = true } },
            pages = {
                d.page{ id = "now", label = "Song", icon = "play", d.column{
                    d.title{ height = 112, pad = { 20, 18, 16, 0 }, size = 66, sub = 16, lyrics = true },
                    d.time{ size = 24, pad = { 20, 0, 20, 9 } },
                    transport(88),
                    d.space{ height = 12 },
                    d.scroll{ weight = 1, bottom = 0, d.folders{ style = "dots" } },
                    d.nav{} } },
            },
        },
    }
end
