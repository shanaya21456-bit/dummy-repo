"""Makes the Expo web export work from any base path (e.g. a hosted artifact page).

The router rewrites the URL as you navigate, so asset URLs are anchored to the page's
original location, captured once before the bundle runs.
"""
import glob, os, re, shutil
idx = 'dist/index.html'
s = open(idx).read()
s = s.replace('src="/_expo/', 'src="./_expo/').replace('href="/_expo/', 'href="./_expo/').replace('href="/favicon', 'href="./favicon')
if '__RP_BASE__' not in s:
    s = s.replace('<head>', '<head><script>window.__RP_BASE__=location.href.split("#")[0].split("?")[0].replace(/[^/]*$/,"");</script>', 1)
if 'claude:search' not in s:
    s = s.replace('<title>Rated Play</title>', '<title>Rated Play</title>\n    <meta name="claude:search" content="Rated Play, a rating-first social badminton app running in demo mode. Sign in, answer a six-question level quiz, book a session at your level, play a nine-round rotation entering scores, and watch your Glicko-2 rating update in an animated reveal. Includes clubs, request-a-session and a host console, styled in sky blue like a padel or tennis club booking app.">', 1)
open(idx, 'w').write(s)
n = 0
for js in glob.glob('dist/_expo/static/js/web/*.js') + glob.glob('dist/expo/static/js/web/*.js'):
    b = open(js).read()
    b, k = re.subn(r'"/assets/([^"]*)"', r'(window.__RP_BASE__+"assets/\1")', b)
    n += k
    open(js, 'w').write(b)
# Hosts may reserve names starting with "_": serve the bundle from expo/ instead of _expo/.
if os.path.isdir('dist/_expo'):
    shutil.rmtree('dist/expo', ignore_errors=True)
    shutil.move('dist/_expo', 'dist/expo')
s = open(idx).read().replace('./_expo/', './expo/')
open(idx, 'w').write(s)
print(f'base-anchored {n} asset paths')
