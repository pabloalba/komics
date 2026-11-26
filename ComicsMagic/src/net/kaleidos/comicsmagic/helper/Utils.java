package net.kaleidos.comicsmagic.helper;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.kaleidos.comicsmagic.R;
import net.kaleidos.comicsmagic.helper.extractor.RarExtractor;
import net.kaleidos.comicsmagic.helper.extractor.ZipExtractor;
import net.kaleidos.comicsmagic.listener.LoadImageListener;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Point;
import android.view.Display;
import android.view.Menu;
import android.view.MenuItem;
import android.view.WindowManager;
import androidx.documentfile.provider.DocumentFile;

public class Utils {
	private static final Object ARCHIVE_CACHE_LOCK = new Object();
	private static final Map<String, Integer> PINNED_ARCHIVES =
			new HashMap<String, Integer>();

	private final Context _context;
	private String currentFile;
	private ArrayList<String> fileNames;

	// constructor
	public Utils(Context context) {
		this._context = context.getApplicationContext();
	}

	// Check supported file extensions
	public static boolean isSupportedFile(String filePath,
			List<String> validExtensions) {
		if (filePath == null) {
			return false;
		}
		String ext = filePath.substring((filePath.lastIndexOf(".") + 1),
				filePath.length());

		return validExtensions.contains(ext.toLowerCase(Locale.getDefault()));
	}

	/*
	 * getting screen width
	 */
	@SuppressLint("NewApi")
	public Point getScreenSize() {
		WindowManager wm = (WindowManager) _context
				.getSystemService(Context.WINDOW_SERVICE);
		Display display = wm.getDefaultDisplay();

		final Point point = new Point();
		try {
			display.getSize(point);
		} catch (java.lang.NoSuchMethodError ignore) { // Older device
			point.x = display.getWidth();
			point.y = display.getHeight();
		}
		return point;
	}

	public File getFirstImageFile(File file) {
		if (Utils.isSupportedFile(file.getName(), AppConstant.COMIC_EXTN_ZIP)) {
			return ZipExtractor.getFirstImageFile(file, _context);
		} else if (Utils.isSupportedFile(file.getName(),
				AppConstant.COMIC_EXTN_RAR)) {
			return RarExtractor.getFirstImageFile(file, _context);
		}
		return null;

	}

	/**
	 * Copies a user-selected document into the app cache so the existing ZIP
	 * and RAR readers can use seekable files without broad storage access.
	 */
	public File getLocalArchiveFile(DocumentFile document) throws IOException {
		return getLocalArchiveFile(document, false);
	}

	public File getLocalArchiveFile(DocumentFile document, boolean pin)
			throws IOException {
		if (document == null || document.isDirectory()) {
			throw new IOException("The selected document is not a file");
		}

		String name = document.getName();
		String extension = "cbz";
		if (name != null && name.lastIndexOf('.') >= 0) {
			extension = name.substring(name.lastIndexOf('.') + 1)
					.toLowerCase(Locale.US);
		}
		if (!AppConstant.COMIC_EXTN.contains(extension)) {
			throw new IOException("Unsupported comic archive");
		}

		long length = document.length();
		long modified = document.lastModified();
		String cacheKey = archiveCacheKey(document, length, modified);
		boolean metadataKnown = length > 0 || modified > 0;
		synchronized (ARCHIVE_CACHE_LOCK) {
			return getLocalArchiveFileLocked(document, extension, cacheKey,
					length, metadataKnown, pin);
		}
	}

	private File getLocalArchiveFileLocked(DocumentFile document,
			String extension, String cacheKey, long length,
			boolean metadataKnown, boolean pin) throws IOException {
		File archiveDir = new File(_context.getCacheDir(), "source-archives");
		if (!archiveDir.exists() && !archiveDir.mkdirs()) {
			throw new IOException("Could not create archive cache");
		}

		File archive = new File(archiveDir, cacheKey + "." + extension);
		String archivePath = archive.getAbsolutePath();
		boolean alreadyPinned = PINNED_ARCHIVES.containsKey(archivePath);
		if (archive.isFile() && archive.length() > 0
				&& (alreadyPinned || (metadataKnown
						&& (length <= 0 || archive.length() == length)))) {
			if (pin) {
				pinArchivePath(archivePath);
			}
			archive.setLastModified(System.currentTimeMillis());
			trimSourceArchiveCache(archiveDir, archive);
			return archive;
		}

		File temporary = new File(archiveDir, cacheKey + ".tmp");
		InputStream input = _context.getContentResolver().openInputStream(
				document.getUri());
		if (input == null) {
			throw new IOException("Could not open the selected comic");
		}
		boolean copied = false;
		try {
			OutputStream output = new FileOutputStream(temporary);
			try {
				byte[] buffer = new byte[8192];
				int count;
				while ((count = input.read(buffer)) != -1) {
					output.write(buffer, 0, count);
				}
				output.flush();
				copied = true;
			} finally {
				output.close();
			}
		} finally {
			input.close();
			if (!copied) {
				temporary.delete();
			}
		}

		if (archive.exists() && !archive.delete()) {
			temporary.delete();
			throw new IOException("Could not replace cached comic");
		}
		if (!temporary.renameTo(archive)) {
			temporary.delete();
			throw new IOException("Could not cache the selected comic");
		}
		if (pin) {
			pinArchivePath(archivePath);
		}
		trimSourceArchiveCache(archiveDir, archive);
		return archive;
	}

	public static void unpinArchive(File archive) {
		if (archive == null) {
			return;
		}
		synchronized (ARCHIVE_CACHE_LOCK) {
			String path = archive.getAbsolutePath();
			Integer count = PINNED_ARCHIVES.get(path);
			if (count != null) {
				if (count <= 1) {
					PINNED_ARCHIVES.remove(path);
				} else {
					PINNED_ARCHIVES.put(path, count - 1);
				}
			}
		}
	}

	private static void pinArchivePath(String path) {
		Integer count = PINNED_ARCHIVES.get(path);
		PINNED_ARCHIVES.put(path, count == null ? 1 : count + 1);
	}

	private static void deleteArchiveIfUnpinned(File archive) {
		synchronized (ARCHIVE_CACHE_LOCK) {
			if (!PINNED_ARCHIVES.containsKey(archive.getAbsolutePath())) {
				archive.delete();
			}
		}
	}

	private static void trimSourceArchiveCache(File archiveDir, File keep) {
		File[] archives = archiveDir.listFiles();
		if (archives == null) {
			return;
		}
		Arrays.sort(archives, new Comparator<File>() {
			@Override
			public int compare(File first, File second) {
				return Long.compare(first.lastModified(), second.lastModified());
			}
		});

		long totalBytes = 0;
		int archiveCount = 0;
		for (File file : archives) {
			if (file.isFile() && !file.getName().endsWith(".tmp")) {
				totalBytes += file.length();
				archiveCount++;
			}
		}
		for (File file : archives) {
			if (totalBytes <= 512L * 1024L * 1024L && archiveCount <= 3) {
				break;
			}
			if (file.equals(keep) || !file.isFile()
					|| file.getName().endsWith(".tmp")
					|| PINNED_ARCHIVES.containsKey(file.getAbsolutePath())) {
				continue;
			}
			long fileLength = file.length();
			if (file.delete()) {
				totalBytes -= fileLength;
				archiveCount--;
			}
		}
	}

	public File getFirstImageFile(DocumentFile document) {
		File archive = null;
		try {
			if (document == null || document.getName() == null) {
				return null;
			}
			long length = document.length();
			long modified = document.lastModified();
			String cacheKey = archiveCacheKey(document, length, modified);
			boolean metadataKnown = length > 0 || modified > 0;
			File thumbnailDir = new File(_context.getCacheDir(), "thumbnail");
			if (!thumbnailDir.exists() && !thumbnailDir.mkdirs()) {
				return null;
			}
			File thumbnail = new File(thumbnailDir, cacheKey + ".jpg");
			if (metadataKnown && thumbnail.isFile() && thumbnail.length() > 0) {
				return thumbnail;
			}
			if (!metadataKnown && thumbnail.exists()) {
				thumbnail.delete();
			}

			archive = getLocalArchiveFile(document, true);
			if (Utils.isSupportedFile(document.getName(),
					AppConstant.COMIC_EXTN_ZIP)) {
				return ZipExtractor.getFirstImageFile(archive, _context,
						cacheKey);
			} else if (Utils.isSupportedFile(document.getName(),
					AppConstant.COMIC_EXTN_RAR)) {
				return RarExtractor.getFirstImageFile(archive, _context,
						cacheKey);
			}
			return null;
		} catch (Exception e) {
			return null;
		} finally {
			// Previews are cached separately, so don't retain a full comic
			// archive for every item rendered in the folder grid.
			if (archive != null) {
				unpinArchive(archive);
				deleteArchiveIfUnpinned(archive);
			}
		}
	}

	private static String archiveCacheKey(DocumentFile document, long length,
			long modified) {
		return Utils.md5(document.getUri().toString() + ":" + length + ":"
				+ modified);
	}

	public static Bitmap decodeSampledBitmapFromFile(String filePath,
			int requestedWidth, int requestedHeight) {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(filePath, bounds);
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
			return null;
		}

		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = calculateInSampleSize(bounds, requestedWidth,
				requestedHeight);
		options.inPreferredConfig = Bitmap.Config.ARGB_8888;
		return BitmapFactory.decodeFile(filePath, options);
	}

	private static int calculateInSampleSize(BitmapFactory.Options bounds,
			int requestedWidth, int requestedHeight) {
		int sampleSize = 1;
		if (requestedWidth <= 0 || requestedHeight <= 0) {
			return sampleSize;
		}
		while (bounds.outWidth / (sampleSize * 2) >= requestedWidth
				|| bounds.outHeight / (sampleSize * 2) >= requestedHeight) {
			sampleSize *= 2;
		}
		return sampleSize;
	}

	public ArrayList<String> getAllImagesNamesFromFile(String fileName) {
		if (fileName.equals(currentFile)) {
			return fileNames;
		}

		currentFile = fileName;
		fileNames = new ArrayList<String>();

		File file = new File(fileName);
		File cacheDir = _context.getCacheDir(); // temp dir

		File comicsDir = new File(cacheDir.getAbsolutePath() + File.separator
				+ "comics");
		comicsDir.mkdir();

		String md5Name = Utils.md5(file.getAbsolutePath());
		File outputDir = new File(comicsDir.getAbsolutePath() + File.separator
				+ md5Name);

		if (Utils.isSupportedFile(file.getName(), AppConstant.COMIC_EXTN_ZIP)) {
			// fileNames = ZipExtractor.getAllImagesFile(file, outputDir);
			fileNames = ZipExtractor.getAllImagesNamesFromFile(file, outputDir);

		} else if (Utils.isSupportedFile(file.getName(),
				AppConstant.COMIC_EXTN_RAR)) {
			// fileNames = RarExtractor.getAllImagesFile(file, outputDir);
			fileNames = RarExtractor.getAllImagesNamesFromFile(file, outputDir);
		}

		return fileNames;
	}

	public ArrayList<String> decompressImageFile(String fileName,
			String internalName, LoadImageListener loadImageListener) {
		ArrayList<String> fileNames = new ArrayList<String>();

		File file = new File(fileName);
		File cacheDir = _context.getCacheDir(); // temp dir

		File comicsDir = new File(cacheDir.getAbsolutePath() + File.separator
				+ "comics");
		comicsDir.mkdir();

		// Delete old comics
		Utils.deleteOldComics(comicsDir);

		String md5Name = Utils.md5(file.getAbsolutePath());
		File outputDir = new File(comicsDir.getAbsolutePath() + File.separator
				+ md5Name);

		outputDir.mkdir();
		if (Utils.isSupportedFile(file.getName(), AppConstant.COMIC_EXTN_ZIP)) {
			ZipExtractor.decompressImageFile(file, outputDir, internalName,
					loadImageListener);

		} else if (Utils.isSupportedFile(file.getName(),
				AppConstant.COMIC_EXTN_RAR)) {
			RarExtractor.decompressImageFile(file, outputDir, internalName,
					loadImageListener);
		}

		return fileNames;
	}

	/**
	 * Delete comics cache. If there are more than 3 comics stored, delete the
	 * oldests
	 * 
	 * @param comicsDir
	 */
	public static void deleteOldComics(File comicsDir) {
		File[] files = comicsDir.listFiles();
		if (files.length > 1) {
			Arrays.sort(files, new Comparator<File>() {
				@Override
				public int compare(File f1, File f2) {
					return Long.valueOf(f1.lastModified()).compareTo(
							f2.lastModified());
				}
			});
			for (int i = 0; i < files.length - 1; i++) {
				Utils.deleteDir(files[i]);
			}
		}
	}

	public void deleteCache() {
		try {
			File dir = _context.getCacheDir();
			if (dir != null && dir.isDirectory()) {
				deleteDir(dir);
			}
		} catch (Exception e) {
		}
	}

	public static boolean deleteDir(File dir) {
		if (dir != null && dir.isDirectory()) {
			String[] children = dir.list();
			for (int i = 0; i < children.length; i++) {
				boolean success = deleteDir(new File(dir, children[i]));
				if (!success) {
					return false;
				}
			}
		}
		return dir.delete();
	}

	public static final String md5(final String s) {
		try {
			// Create MD5 Hash
			MessageDigest digest = java.security.MessageDigest
					.getInstance("MD5");
			digest.update(s.getBytes());
			byte messageDigest[] = digest.digest();

			// Create Hex String
			StringBuffer hexString = new StringBuffer();
			for (int i = 0; i < messageDigest.length; i++) {
				String h = Integer.toHexString(0xFF & messageDigest[i]);
				while (h.length() < 2)
					h = "0" + h;
				hexString.append(h);
			}
			return hexString.toString();

		} catch (NoSuchAlgorithmException e) {
			e.printStackTrace();
		}
		return "";
	}

	public static Bitmap readBitmapFromStream(InputStream in)
			throws IOException {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		int count;
		while ((count = in.read(buffer)) != -1) {
			output.write(buffer, 0, count);
		}
		byte[] compressedImage = output.toByteArray();

		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(compressedImage, 0, compressedImage.length,
				bounds);
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
			return null;
		}
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = calculateInSampleSize(bounds, 284, 400);
		options.inPreferredConfig = Bitmap.Config.ARGB_8888;
		return BitmapFactory.decodeByteArray(compressedImage, 0,
				compressedImage.length, options);
	}

	public static Bitmap readBitmapFromAsset(Context context, String strName) {
		AssetManager assetManager = context.getAssets();

		InputStream istr;
		Bitmap bitmap = null;
		try {
			istr = assetManager.open(strName);
			bitmap = BitmapFactory.decodeStream(istr);
		} catch (IOException e) {
			return null;
		}

		return bitmap;
	}

	public static void markSelectedItemAsChecked(Menu menu,
			SharedPreferences preferences) {
		int fitStyle = preferences.getInt("fitStyle", AppConstant.FIT_WIDTH);

		int id = -1;
		switch (fitStyle) {
		case AppConstant.FIT_WIDTH:
			id = R.id.fit_width;
			break;
		case AppConstant.FIT_HEIGHT:
			id = R.id.fit_height;
			break;
		case AppConstant.FIT_IMAGE:
			id = R.id.fit_image;
			break;
		case AppConstant.FIT_MAGIC:
			id = R.id.fit_magic;
			break;
		}

		if (id != -1) {
			if (menu != null && menu.findItem(id) != null) {
				menu.findItem(id).setChecked(true);
			}
		}

	}

	public static int saveFitPreferenceFromMenu(MenuItem item,
			SharedPreferences.Editor editPreferences) {
		int fitStyle = -1;
		item.setChecked(true);
		// Handle item selection
		int itemId = item.getItemId();
		if (itemId == R.id.fit_width) {
			fitStyle = AppConstant.FIT_WIDTH;
		} else if (itemId == R.id.fit_height) {
			fitStyle = AppConstant.FIT_HEIGHT;
		} else if (itemId == R.id.fit_image) {
			fitStyle = AppConstant.FIT_IMAGE;
		} else if (itemId == R.id.fit_magic) {
			fitStyle = AppConstant.FIT_MAGIC;
		}
		editPreferences.putInt("fitStyle", fitStyle);
		editPreferences.commit();
		return fitStyle;
	}

	public static String absolutePathToString(String absolutePath) {
		return absolutePath.replace("/", "_____").replace("\\", "zzzzz");
	}

	public static String stringToAbsolutePath(String str) {
		return str.replace("zzzzz", "\\").replaceAll("_____", "/");
	}

}
