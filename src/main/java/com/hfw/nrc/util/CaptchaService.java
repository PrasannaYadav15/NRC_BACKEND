package com.hfw.nrc.util;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

/**
 * Image captcha for /login, modeled on KABHI_BACKEND's flow (CaptchaController
 * + inline verification in KabhiUsersController): generate a distorted-text
 * image server-side, hand the client an opaque id + the image, verify the
 * typed answer against the id at login and delete it immediately after (one
 * use only, anti-replay). KABHI backs this with Redis; NRC_BACKEND has no
 * Redis dependency and this is a single-instance local deployment, so an
 * in-memory store (with the same short TTL) is the equivalent here - see
 * KABHI's own in-code comment flagging its 600s TTL as "TEMP, revert before
 * deploy"; this uses a real 120s TTL from the start.
 *
 * No new dependency added (no kaptcha/jcaptcha library) - plain java.awt/
 * ImageIO, which works headless (no display needed) for pure image
 * generation.
 */
@Component
public class CaptchaService {

	private static final int TTL_MS = 120_000;
	private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O/1/I - avoids ambiguity
	// Security audit finding (Vulnerability Point #9, CWE-804 "Improper
	// implementation of CAPTCHA" / guessable CAPTCHA): the original version
	// (fixed font, fixed spacing, mild rotation only, plain white
	// background) was readable enough by basic OCR to be solved
	// automatically with little effort. Length bumped 5->6 and the
	// renderer rewritten below with real anti-OCR hardening: randomized
	// fonts/scale/spacing per character, background texture, noise lines
	// forced through the text band, and a global sine-wave pixel warp
	// (the single biggest OCR-defeating change - distorts character shapes
	// non-linearly, which simple segment-and-match OCR can't normalize
	// away the way it can a plain per-character rotation).
	private static final int LENGTH = 6;
	private static final int WIDTH = 200;
	private static final int HEIGHT = 70;
	private static final String[] FONT_NAMES = { "Serif", "SansSerif", "Monospaced" };

	private final ConcurrentHashMap<String, Entry> store = new ConcurrentHashMap<>();
	private final Random random = new Random();

	private static class Entry {
		final String answer;
		final long expiresAt;

		Entry(String answer, long expiresAt) {
			this.answer = answer;
			this.expiresAt = expiresAt;
		}
	}

	public static class Captcha {
		public final String captchaId;
		public final String imageDataUrl;
		/** Only set when nrc.captcha.debug-expose-answer=true (application-local.properties, never committed/shared) - lets local dev/automated testing read the answer without OCR-ing the rendered image. Null in every other environment. */
		public final String debugAnswer;

		Captcha(String captchaId, String imageDataUrl, String debugAnswer) {
			this.captchaId = captchaId;
			this.imageDataUrl = imageDataUrl;
			this.debugAnswer = debugAnswer;
		}
	}

	@org.springframework.beans.factory.annotation.Value("${nrc.captcha.debug-expose-answer:false}")
	private boolean debugExposeAnswer;

	public Captcha generate() {
		purgeExpired();

		StringBuilder sb = new StringBuilder(LENGTH);
		for (int i = 0; i < LENGTH; i++) {
			sb.append(CHARS.charAt(random.nextInt(CHARS.length())));
		}
		String text = sb.toString();
		String id = UUID.randomUUID().toString();
		store.put(id, new Entry(text, System.currentTimeMillis() + TTL_MS));

		return new Captcha(id, "data:image/png;base64," + renderBase64(text), debugExposeAnswer ? text : null);
	}

	/** One-shot: the id is removed whether the answer matches or not (anti-replay). */
	public boolean verify(String captchaId, String answer) {
		if (captchaId == null || answer == null) {
			return false;
		}
		Entry entry = store.remove(captchaId);
		if (entry == null || System.currentTimeMillis() > entry.expiresAt) {
			return false;
		}
		// Case-sensitive on purpose (user explicit request): the rendered
		// text is always uppercase (CHARS is uppercase-only), so an
		// equalsIgnoreCase check let "nbh3n3" pass for a rendered "NBH3N3" -
		// weakens the captcha by silently widening the accepted answer set
		// beyond what's actually shown.
		return entry.answer.equals(answer.trim());
	}

	private void purgeExpired() {
		long now = System.currentTimeMillis();
		store.entrySet().removeIf(e -> now > e.getValue().expiresAt);
	}

	private String renderBase64(String text) {
		BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		g.setColor(Color.WHITE);
		g.fillRect(0, 0, WIDTH, HEIGHT);

		// Background texture - plain white background made simple per-pixel
		// color-threshold segmentation trivial for OCR. A faint random speckle
		// field (light enough to stay out of the way of human reading) breaks
		// that assumption without hurting legibility.
		for (int i = 0; i < 220; i++) {
			int shade = 210 + random.nextInt(40);
			g.setColor(new Color(shade, shade, shade));
			g.fillOval(random.nextInt(WIDTH), random.nextInt(HEIGHT), 2, 2);
		}

		// Noise lines forced through the text's vertical band (not fully
		// random y-range) so they actually cross character strokes instead of
		// sitting in empty margin space where OCR can trivially ignore them.
		for (int i = 0; i < 5; i++) {
			g.setColor(new Color(random.nextInt(180), random.nextInt(180), random.nextInt(180)));
			int y1 = HEIGHT / 2 - 18 + random.nextInt(36);
			int y2 = HEIGHT / 2 - 18 + random.nextInt(36);
			g.setStroke(new java.awt.BasicStroke(1.5f));
			g.drawLine(0, y1, WIDTH, y2);
		}

		// Per-character: randomized font family/size/rotation/baseline and
		// variable (occasionally overlapping) spacing - a fixed font at fixed
		// spacing is exactly the consistency OCR engines rely on.
		int x = 10;
		for (char c : text.toCharArray()) {
			String fontName = FONT_NAMES[random.nextInt(FONT_NAMES.length)];
			int fontSize = 30 + random.nextInt(8);
			g.setFont(new Font(fontName, Font.BOLD, fontSize));
			g.setColor(new Color(20 + random.nextInt(90), 20 + random.nextInt(90), 20 + random.nextInt(90)));

			int y = HEIGHT / 2 + 10 + random.nextInt(14) - 7;
			double angle = (random.nextDouble() - 0.5) * 0.7;
			g.rotate(angle, x, y);
			g.drawString(String.valueOf(c), x, y);
			g.rotate(-angle, x, y);

			x += 22 + random.nextInt(10); // variable, sometimes-tight spacing
		}

		g.dispose();

		BufferedImage warped = applyWaveDistortion(image);

		try {
			ByteArrayOutputStream baos = new ByteArrayOutputStream();
			ImageIO.write(warped, "png", baos);
			return Base64.getEncoder().encodeToString(baos.toByteArray());
		} catch (IOException e) {
			throw new IllegalStateException("Failed to render captcha image", e);
		}
	}

	/**
	 * Classic CAPTCHA hardening technique: remap every output pixel to a
	 * sine-shifted source coordinate, so character outlines come out visibly
	 * wavy rather than straight. This is the single most effective change
	 * here against automated OCR - rotation/noise alone leaves character
	 * shapes geometrically "clean" (straight strokes an OCR model is trained
	 * on); a non-linear warp distorts the actual stroke geometry itself,
	 * which is far harder for standard OCR pipelines to normalize away.
	 * Amplitude/period are randomized per-image so the distortion itself
	 * isn't a predictable, learnable pattern either.
	 */
	private BufferedImage applyWaveDistortion(BufferedImage src) {
		BufferedImage out = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
		double amplitudeX = 2.5 + random.nextDouble() * 2.0;
		double amplitudeY = 1.5 + random.nextDouble() * 1.5;
		double periodX = 10 + random.nextDouble() * 6;
		double periodY = 14 + random.nextDouble() * 8;
		double phase = random.nextDouble() * Math.PI * 2;

		for (int y = 0; y < HEIGHT; y++) {
			for (int x = 0; x < WIDTH; x++) {
				int srcX = x + (int) Math.round(amplitudeX * Math.sin((y / periodY) + phase));
				int srcY = y + (int) Math.round(amplitudeY * Math.sin((x / periodX) + phase));
				srcX = Math.max(0, Math.min(WIDTH - 1, srcX));
				srcY = Math.max(0, Math.min(HEIGHT - 1, srcY));
				out.setRGB(x, y, src.getRGB(srcX, srcY));
			}
		}
		return out;
	}
}
