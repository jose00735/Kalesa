"""Arma el ícono de la estación a partir del kit gráfico de Kalesa.

- 48 px en adelante: el ícono de la app (icono_1N: corona y «Kalesa» sobre azul).
- 16 a 32 px: solo la corona dorada sobre el mismo cuadro azul, para que se lea en la barra de tareas.

Uso: python tools/hacer_icono.py <carpeta del Kalesa_Kit_Grafico>
Escribe recursos/icono.ico, recursos/ventana-64.rgba (corona) y recursos/logo-96.rgba (ícono completo).
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw

kit = Path(sys.argv[1])
salida = Path(__file__).resolve().parent.parent / "recursos"
salida.mkdir(exist_ok=True)

completo = Image.open(kit / "02_Icono_app" / "icono_1N_1024px.png").convert("RGBA")
corona = Image.open(kit / "03_Simbolo_corona" / "PNG" / "corona_dorado_1024px.png").convert("RGBA")
corona = corona.crop(corona.getbbox())

# Color del fondo del ícono (tomado del propio ícono, lejos del texto) y del filete dorado.
W = completo.width
azul = completo.getpixel((int(W * 0.5), int(W * 0.12)))
oro = (188, 135, 67, 255)

def solo_corona(n: int) -> Image.Image:
    g = 256  # se dibuja grande y se reduce: bordes limpios
    im = Image.new("RGBA", (g, g), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    r = int(g * 0.2)
    d.rounded_rectangle([0, 0, g - 1, g - 1], radius=r, fill=azul)
    d.rounded_rectangle([int(g * .06), int(g * .06), g - 1 - int(g * .06), g - 1 - int(g * .06)], radius=int(r * .8), outline=oro, width=max(2, g // 64))
    ancho = int(g * 0.66)
    c = corona.resize((ancho, int(corona.height * ancho / corona.width)), Image.Resampling.LANCZOS)
    im.alpha_composite(c, ((g - c.width) // 2, (g - c.height) // 2))
    return im.resize((n, n), Image.Resampling.LANCZOS)

def icono_completo(n: int) -> Image.Image:
    return completo.resize((n, n), Image.Resampling.LANCZOS)

tamanos = [16, 20, 24, 32, 40, 48, 64, 128, 256]
imgs = [solo_corona(n) if n <= 32 else icono_completo(n) for n in tamanos]
imgs[-1].save(salida / "icono.ico", format="ICO", sizes=[(n, n) for n in tamanos], append_images=imgs[:-1])
# Pillow guarda en el .ico la imagen base reducida a cada tamaño; se reescribe con cada una a mano:
import io, struct
def ico(imagenes):
    datos = []
    for im in imagenes:
        b = io.BytesIO(); im.save(b, format="PNG"); datos.append(b.getvalue())
    cab = struct.pack("<HHH", 0, 1, len(imagenes))
    off = 6 + 16 * len(imagenes)
    dirs = b""
    for im, d in zip(imagenes, datos):
        w = im.width if im.width < 256 else 0
        dirs += struct.pack("<BBBBHHII", w, w, 0, 0, 1, 32, len(d), off)
        off += len(d)
    return cab + dirs + b"".join(datos)
(salida / "icono.ico").write_bytes(ico(imgs))
(salida / "ventana-64.rgba").write_bytes(solo_corona(64).tobytes())
(salida / "logo-96.rgba").write_bytes(icono_completo(96).tobytes())
solo_corona(256).save(salida / "corona-256.png")
print("listo:", ", ".join(p.name for p in sorted(salida.iterdir())))
