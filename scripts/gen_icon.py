# FPS Meter Android
# Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
# SPDX-License-Identifier: MIT

import math
import re
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

# 2-Color Palette:
# Background: Deep Obsidian Dark Charcoal (#0F141C)
# Accent: Electric Performance Mint (#00E676)
BG_COLOR = (15, 20, 28, 255)
ACCENT_COLOR = (0, 230, 118, 255)
TRANSPARENT = (0, 0, 0, 0)

REPO_ROOT = Path(__file__).resolve().parent.parent
ICON_PNG = REPO_ROOT / "icon" / "icon.png"
DOCS_ICON_PNG = REPO_ROOT / "docs" / "assets" / "icon.png"
FASTLANE_ICON_PNG = REPO_ROOT / "fastlane" / "metadata" / "android" / "en-US" / "images" / "icon.png"
RES_DIR = REPO_ROOT / "app" / "src" / "main" / "res"

# Exact Material Icons "Speed" (24x24 viewport) paths
SPEED_ARC_PATH = (
    "M20.38,8.57l-1.23,1.85a8,8 0 0,1 -0.22,7.58H5.07"
    "A8,8 0 0,1 15.58,6.85l1.85,-1.23"
    "A10,10 0 0,0 3.35,19a2,2 0 0,0 1.72,1h13.85"
    "a2,2 0 0,0 1.74,-1 10,10 0 0,0 -0.27,-10.44z"
)
SPEED_NEEDLE_PATH = (
    "M10.59,15.41a2,2 0 0,0 2.83,0l5.66,-8.49 -8.49,5.66a2,2 0 0,0 0,2.83z"
)


def sample_svg_arc(x1, y1, rx, ry, phi_deg, large_arc, sweep, x2, y2, steps=96):
    """Convert an SVG elliptical arc command into densely sampled (x, y) points."""
    if rx == 0 or ry == 0:
        return [(x2, y2)]

    rx = abs(rx)
    ry = abs(ry)
    phi = math.radians(phi_deg)
    cos_phi, sin_phi = math.cos(phi), math.sin(phi)

    dx2 = (x1 - x2) / 2.0
    dy2 = (y1 - y2) / 2.0
    x1p = cos_phi * dx2 + sin_phi * dy2
    y1p = -sin_phi * dx2 + cos_phi * dy2

    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1.0:
        s = math.sqrt(lam)
        rx *= s
        ry *= s

    num = max(0.0, rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p)
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = math.sqrt(num / den) if den > 1e-12 else 0.0
    if large_arc == sweep:
        coef = -coef

    cxp = coef * (rx * y1p / ry)
    cyp = coef * (-ry * x1p / rx)

    cx = cos_phi * cxp - sin_phi * cyp + (x1 + x2) / 2.0
    cy = sin_phi * cxp + cos_phi * cyp + (y1 + y2) / 2.0

    def angle(ux, uy, vx, vy):
        dot = ux * vx + uy * vy
        mag = math.hypot(ux, uy) * math.hypot(vx, vy)
        cos_a = max(-1.0, min(1.0, dot / mag)) if mag > 1e-12 else 1.0
        ang = math.acos(cos_a)
        if ux * vy - uy * vx < 0:
            ang = -ang
        return ang

    ux = (x1p - cxp) / rx
    uy = (y1p - cyp) / ry
    vx = (-x1p - cxp) / rx
    vy = (-y1p - cyp) / ry

    theta1 = angle(1.0, 0.0, ux, uy)
    dtheta = angle(ux, uy, vx, vy)
    if not sweep and dtheta > 0:
        dtheta -= 2.0 * math.pi
    elif sweep and dtheta < 0:
        dtheta += 2.0 * math.pi

    pts = []
    for i in range(1, steps + 1):
        t = theta1 + dtheta * (i / steps)
        cos_t, sin_t = math.cos(t), math.sin(t)
        px = cos_phi * rx * cos_t - sin_phi * ry * sin_t + cx
        py = sin_phi * rx * cos_t + cos_phi * ry * sin_t + cy
        pts.append((px, py))
    return pts


def parse_svg_path_to_polygon(path_d, scale=1.0, ox=0.0, oy=0.0):
    """Parse an SVG path containing M/L/H/V/A/Z (abs/rel) into scaled polygon points."""
    tokens = re.findall(r"[A-Za-z]|-?\d*\.?\d+(?:[eE][-+]?\d+)?", path_d)
    idx = 0
    cmd = None
    cx, cy = 0.0, 0.0
    sx, sy = 0.0, 0.0
    pts = []

    def next_float():
        nonlocal idx
        val = float(tokens[idx])
        idx += 1
        return val

    while idx < len(tokens):
        if tokens[idx].isalpha():
            cmd = tokens[idx]
            idx += 1

        if cmd in ("M", "m"):
            x, y = next_float(), next_float()
            if cmd == "m":
                x += cx
                y += cy
            cx, cy = x, y
            sx, sy = x, y
            pts.append((ox + cx * scale, oy + cy * scale))
            cmd = "L" if cmd == "M" else "l"
        elif cmd in ("L", "l"):
            x, y = next_float(), next_float()
            if cmd == "l":
                x += cx
                y += cy
            cx, cy = x, y
            pts.append((ox + cx * scale, oy + cy * scale))
        elif cmd in ("H", "h"):
            x = next_float()
            cx = cx + x if cmd == "h" else x
            pts.append((ox + cx * scale, oy + cy * scale))
        elif cmd in ("V", "v"):
            y = next_float()
            cy = cy + y if cmd == "v" else y
            pts.append((ox + cx * scale, oy + cy * scale))
        elif cmd in ("A", "a"):
            rx = next_float()
            ry = next_float()
            phi = next_float()
            large_arc = int(next_float())
            sweep = int(next_float())
            x = next_float()
            y = next_float()
            if cmd == "a":
                x += cx
                y += cy
            arc_pts = sample_svg_arc(cx, cy, rx, ry, phi, large_arc, sweep, x, y)
            for px, py in arc_pts:
                pts.append((ox + px * scale, oy + py * scale))
            cx, cy = x, y
        elif cmd in ("Z", "z"):
            cx, cy = sx, sy
            cmd = None
        else:
            raise ValueError(f"Unsupported SVG command: {cmd}")

    return pts


def generate_centered_foreground(size=2048):
    # Supersample at 2x (4096x4096) for crisp anti-aliased edges
    work_size = size * 2
    raw_img = Image.new("RGBA", (work_size, work_size), TRANSPARENT)
    draw = ImageDraw.Draw(raw_img)

    # Render 24x24 Material Speed icon scaled cleanly into work_size
    unit_scale = work_size / 24.0
    arc_poly = parse_svg_path_to_polygon(SPEED_ARC_PATH, scale=unit_scale)
    needle_poly = parse_svg_path_to_polygon(SPEED_NEEDLE_PATH, scale=unit_scale)

    draw.polygon(arc_poly, fill=ACCENT_COLOR)
    draw.polygon(needle_poly, fill=ACCENT_COLOR)

    # Auto-center inside Android adaptive icon safe zone (56% of 108dp canvas)
    bbox = raw_img.getbbox()
    content_w = bbox[2] - bbox[0]
    content_h = bbox[3] - bbox[1]

    target_size = size * 0.56
    scale = target_size / max(content_w, content_h)

    cropped = raw_img.crop(bbox)
    new_w = int(round(content_w * scale))
    new_h = int(round(content_h * scale))
    resized = cropped.resize((new_w, new_h), Image.Resampling.LANCZOS)

    final_canvas = Image.new("RGBA", (size, size), TRANSPARENT)
    paste_x = int(round((size - new_w) / 2.0))
    paste_y = int(round((size - new_h) / 2.0))
    final_canvas.paste(resized, (paste_x, paste_y), resized)

    return final_canvas


def create_legacy_icon(fg_master, size, is_round=False):
    work_size = size * 2
    base = Image.new("RGBA", (work_size, work_size), TRANSPARENT)
    draw = ImageDraw.Draw(base)

    if is_round:
        draw.ellipse((0, 0, work_size, work_size), fill=BG_COLOR)
    else:
        radius = int(work_size * 0.22)
        draw.rounded_rectangle((0, 0, work_size, work_size), radius=radius, fill=BG_COLOR)

    fg_scaled = fg_master.resize((work_size, work_size), Image.Resampling.LANCZOS)
    base.alpha_composite(fg_scaled)
    return base.resize((size, size), Image.Resampling.LANCZOS)


def generate_glass_background(size=1024):
    """Generate a frosted dark glass adaptive icon background with subtle mint glow and top sheen."""
    img = Image.new("RGBA", (size, size), BG_COLOR)
    px = img.load()
    cx = size / 2.0
    cy = size / 2.0
    max_r = size * 0.42

    # Subtle vertical obsidian-slate depth + soft central mint ambient glow
    for y in range(size):
        fy = y / (size - 1)
        # Base vertical gradient: #151E2C (top) -> #0B1018 (bottom)
        base_r = 21.0 * (1.0 - fy) + 11.0 * fy
        base_g = 30.0 * (1.0 - fy) + 16.0 * fy
        base_b = 44.0 * (1.0 - fy) + 24.0 * fy

        # Top-left diagonal frosted glass sheen
        for x in range(size):
            fx = x / (size - 1)
            dist = math.hypot(x - cx, y - cy)
            glow = max(0.0, 1.0 - (dist / max_r))
            glow = glow * glow * 0.24

            # Soft upper-left specular glass reflection
            diag = (1.0 - fx * 0.65 - fy * 0.85)
            sheen = max(0.0, diag) ** 2.2 * 0.16

            r = min(255, int(base_r + 0.0 * glow + 255.0 * sheen))
            g = min(255, int(base_g + 230.0 * glow + 255.0 * sheen))
            b = min(255, int(base_b + 118.0 * glow + 255.0 * sheen))
            px[x, y] = (r, g, b, 255)

    return img


def generate_glass_foreground(size=2048):
    """Generate the Material Speed gauge with subtle glass bevel gradient and soft drop shadow."""
    fg_flat = generate_centered_foreground(size)

    # Create subtle top-to-bottom luminous mint gradient (#72FFB8 -> #00E676 -> #00C864)
    grad = Image.new("RGBA", (size, size), TRANSPARENT)
    gpx = grad.load()
    for y in range(size):
        # Gauge sits roughly between 22% and 78% of canvas
        t = max(0.0, min(1.0, (y / size - 0.22) / 0.56))
        if t < 0.5:
            u = t * 2.0
            r = int(114 * (1.0 - u) + 0 * u)
            g = int(255 * (1.0 - u) + 230 * u)
            b = int(184 * (1.0 - u) + 118 * u)
        else:
            u = (t - 0.5) * 2.0
            r = 0
            g = int(230 * (1.0 - u) + 196 * u)
            b = int(118 * (1.0 - u) + 98 * u)
        for x in range(size):
            gpx[x, y] = (r, g, b, 255)

    # Mask gradient with the flat foreground alpha
    _, _, _, alpha = fg_flat.split()
    grad.putalpha(alpha)

    # Soft dark drop shadow beneath the gauge for floating glass depth
    shadow_alpha = alpha.filter(ImageFilter.GaussianBlur(radius=size * 0.018))
    shadow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    shadow_fill = Image.new("RGBA", (size, size), (0, 0, 0, 120))
    shadow.paste(shadow_fill, (0, int(size * 0.012)), shadow_alpha)

    # Subtle outer mint glow around the gauge
    glow_alpha = alpha.filter(ImageFilter.GaussianBlur(radius=size * 0.025))
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    glow_fill = Image.new("RGBA", (size, size), (0, 230, 118, 55))
    glow.paste(glow_fill, (0, 0), glow_alpha)

    combined = Image.alpha_composite(glow, shadow)
    combined = Image.alpha_composite(combined, grad)
    return combined


def create_glass_legacy_icon(bg_master, fg_master, size, is_round=False):
    work_size = size * 2
    bg_scaled = bg_master.resize((work_size, work_size), Image.Resampling.LANCZOS)
    fg_scaled = fg_master.resize((work_size, work_size), Image.Resampling.LANCZOS)
    composed = Image.alpha_composite(bg_scaled, fg_scaled)

    # Mask into rounded square or circle with a crisp translucent glass rim
    mask = Image.new("L", (work_size, work_size), 0)
    mdraw = ImageDraw.Draw(mask)
    radius = int(work_size * 0.22)
    if is_round:
        mdraw.ellipse((0, 0, work_size - 1, work_size - 1), fill=255)
    else:
        mdraw.rounded_rectangle((0, 0, work_size - 1, work_size - 1), radius=radius, fill=255)

    base = Image.new("RGBA", (work_size, work_size), TRANSPARENT)
    base.paste(composed, (0, 0), mask)

    # Subtle frosted glass rim stroke
    rim = Image.new("RGBA", (work_size, work_size), TRANSPARENT)
    rdraw = ImageDraw.Draw(rim)
    stroke_w = max(2, int(work_size * 0.010))
    inset = stroke_w // 2
    if is_round:
        rdraw.ellipse(
            (inset, inset, work_size - 1 - inset, work_size - 1 - inset),
            outline=(255, 255, 255, 64),
            width=stroke_w,
        )
    else:
        rdraw.rounded_rectangle(
            (inset, inset, work_size - 1 - inset, work_size - 1 - inset),
            radius=max(1, radius - inset),
            outline=(255, 255, 255, 64),
            width=stroke_w,
        )
    base = Image.alpha_composite(base, rim)
    return base.resize((size, size), Image.Resampling.LANCZOS)


def generate_and_deploy_all():
    fg_master = generate_centered_foreground(2048)
    glass_bg_master = generate_glass_background(512)
    glass_fg_master = generate_glass_foreground(1024)

    # 1. Output 512x512 square glass icon (repo icon/icon.png, docs website, F-Droid fastlane)
    glass_512 = create_glass_legacy_icon(glass_bg_master, glass_fg_master, 512, is_round=False)
    for out_path in (ICON_PNG, DOCS_ICON_PNG, FASTLANE_ICON_PNG):
        out_path.parent.mkdir(parents=True, exist_ok=True)
        glass_512.save(out_path, "PNG")
        print(f"Saved: {out_path}")

    # 2. Output all Android mipmap buckets
    densities = {
        "mipmap-mdpi": (48, 108),
        "mipmap-hdpi": (72, 162),
        "mipmap-xhdpi": (96, 216),
        "mipmap-xxhdpi": (144, 324),
        "mipmap-xxxhdpi": (192, 432),
    }

    for folder, (icon_sz, fg_sz) in densities.items():
        folder_path = RES_DIR / folder
        folder_path.mkdir(parents=True, exist_ok=True)

        # Standard launcher icons
        sq_img = create_legacy_icon(fg_master, icon_sz, is_round=False)
        sq_img.save(folder_path / "ic_launcher.webp", "WEBP", quality=95)

        rd_img = create_legacy_icon(fg_master, icon_sz, is_round=True)
        rd_img.save(folder_path / "ic_launcher_round.webp", "WEBP", quality=95)

        fg_sz_img = fg_master.resize((fg_sz, fg_sz), Image.Resampling.LANCZOS)
        fg_sz_img.save(folder_path / "ic_launcher_foreground.png", "PNG")

        # Glass launcher icons
        gsq_img = create_glass_legacy_icon(glass_bg_master, glass_fg_master, icon_sz, is_round=False)
        gsq_img.save(folder_path / "ic_launcher_glass.webp", "WEBP", quality=95)

        grd_img = create_glass_legacy_icon(glass_bg_master, glass_fg_master, icon_sz, is_round=True)
        grd_img.save(folder_path / "ic_launcher_glass_round.webp", "WEBP", quality=95)

        gbg_sz_img = glass_bg_master.resize((fg_sz, fg_sz), Image.Resampling.LANCZOS)
        gbg_sz_img.save(folder_path / "ic_launcher_glass_background.png", "PNG")

        gfg_sz_img = glass_fg_master.resize((fg_sz, fg_sz), Image.Resampling.LANCZOS)
        gfg_sz_img.save(folder_path / "ic_launcher_glass_foreground.png", "PNG")

        print(f"Generated {folder}: {icon_sz}x{icon_sz} (sq/rd) and {fg_sz}x{fg_sz} (fg/glass)")


if __name__ == "__main__":
    generate_and_deploy_all()
