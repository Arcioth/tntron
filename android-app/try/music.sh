#!/bin/bash
# Makes a small music library to try the app with: different file types, tags, covers, one song with words. music.sh DIR [known]
set -e
D=${1:?}; mkdir -p "$D/Night drive" "$D/Slow Sunday" "$D/Gym"
song() { # file, title, artist, seconds, tone, beats a minute, cover source, codec...
  local f=$1 t=$2 a=$3 s=$4 hz=$5 bpm=$6 pic=$7; shift 7
  local c; c=$(mktemp --suffix .jpg); ffmpeg -v error -y -f lavfi -i "$pic" -frames:v 1 "$c"
  local art=(-map 1:v -c:v copy -disposition:v attached_pic); case "$f" in *.ogg|*.opus) art=();; esac
  ffmpeg -v error -y -f lavfi -i "aevalsrc='0.25*sin(2*PI*$hz*t)+0.18*sin(2*PI*$hz*1.5*t)*(0.5+0.5*sin(2*PI*0.2*t))+0.5*sin(2*PI*55*t)*exp(-12*mod(t,60/$bpm))':s=44100:d=$s,aformat=channel_layouts=stereo" -i "$c" \
    -map 0:a "${art[@]}" -metadata title="$t" -metadata artist="$a" -metadata album="$(basename "$(dirname "$f")")" "$@" "$f"
}
song "$D/Night drive/01 Last Tram Home.mp3" "Last Tram Home" "Paper Satellites" 95 220 120 "gradients=s=600x600:c0=0x101c4c:c1=0xf2b233:x0=0:y0=0:x1=600:y1=600" -c:a libmp3lame -b:a 128k -id3v2_version 3 &
song "$D/Night drive/02 Low Orbit.m4a" "Low Orbit" "Kestrel Row" 120 174 96 "mandelbrot=s=600x600:start_scale=0.02:start_x=-0.743:start_y=0.131" -c:a aac -b:a 128k &
song "$D/Night drive/10 Static Bloom.flac" "Static Bloom" "Oda Lume" 80 261 128 "gradients=s=600x600:c0=0xff4f8b:c1=0xffd6e4:x0=300:y0=0:x1=300:y1=600:type=radial" -c:a flac &
song "$D/Slow Sunday/Salt Flats.mp3" "Salt Flats" "Mirelle Voss" 140 146 72 "testsrc2=s=600x600" -c:a libmp3lame -b:a 128k -id3v2_version 3 &
song "$D/Slow Sunday/A very long title that does not fit on one line of any phone.mp3" "A very long title that does not fit on one line of any phone" "An artist with a very long name as well, featuring somebody else" 60 196 84 "gradients=s=600x600:c0=0x0b6e4f:c1=0xf6f7eb:x0=0:y0=600:x1=600:y1=0" -c:a libmp3lame -b:a 128k -id3v2_version 3 &
song "$D/Gym/Red Kite.ogg" "Red Kite" "Tessa Quill" 75 330 140 "color=c=red:s=60x60" -c:a libvorbis -q:a 4 &
song "$D/Gym/Ember Road.mp3" "Ember Road" "Juno Marsh" 90 123 132 "gradients=s=600x600:c0=0xff5a3c:c1=0x3b0f3a:x0=300:y0=0:x1=300:y1=600" -c:a libmp3lame -b:a 128k -id3v2_version 3 &
# A name that lyrics services know, for trying them; the sound is still the one from above.
[ "$2" = known ] && song "$D/Slow Sunday/Never Gonna Give You Up.mp3" "Never Gonna Give You Up" "Rick Astley" 213 233 113 "gradients=s=600x600:c0=0x2a4d8f:c1=0xf0d9b5:x0=0:y0=0:x1=600:y1=0" -c:a libmp3lame -b:a 128k -id3v2_version 3 &
wait
printf '[00:01.00]The last doors fold\n[00:05.00]The city hums below\n[00:09.00]Every window yellow\n[00:13.00]Every street asleep\n[00:20.00]One more stop to go\n' > "$D/Night drive/01 Last Tram Home.lrc"
find "$D" -type f | wc -l
