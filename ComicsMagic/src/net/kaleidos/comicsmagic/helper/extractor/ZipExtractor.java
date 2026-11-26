package net.kaleidos.comicsmagic.helper.extractor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import net.kaleidos.comicsmagic.helper.AppConstant;
import net.kaleidos.comicsmagic.helper.Utils;
import net.kaleidos.comicsmagic.listener.LoadImageListener;
import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;

public class ZipExtractor {

	public static File getFirstImageFile(File file, Context context) {
		String key = Utils.md5(file.getAbsolutePath() + ":"
				+ file.lastModified() + ":" + file.length());
		return getFirstImageFile(file, context, key);
	}

	public static File getFirstImageFile(File file, Context context,
			String thumbnailKey) {
		File outputFile = null;
		try {
			File outputDir = context.getCacheDir(); // temp dir
			File thumbnailDir = new File(outputDir.getAbsolutePath()
					+ File.separator + "thumbnail");
			thumbnailDir.mkdirs();

			outputFile = new File(thumbnailDir,
					thumbnailKey + ".jpg");
			if (!outputFile.exists()) {
				try (ZipFile zipFile = new ZipFile(file)) {
					Enumeration<? extends ZipEntry> zipEntries = zipFile.entries();
					String firstImage = "";
					ZipEntry firstImageEntry = null;
					while (zipEntries.hasMoreElements()) {
						ZipEntry ze = zipEntries.nextElement();
						if (!ze.isDirectory()
								&& Utils.isSupportedFile(ze.getName(),
										AppConstant.IMAGE_EXTN)) {
							if (firstImage.isEmpty()
									|| firstImage.compareToIgnoreCase(
											ze.getName()) > 0) {
								firstImage = ze.getName();
								firstImageEntry = ze;
							}
						}
					}

					if (firstImageEntry != null) {
						try (InputStream in = zipFile
								.getInputStream(firstImageEntry);
								FileOutputStream fout = new FileOutputStream(
										outputFile)) {
							Bitmap source = Utils.readBitmapFromStream(in);
							if (source != null) {
								Bitmap thumbnail = Bitmap.createScaledBitmap(
										source, 71, 100, false);
								ByteArrayOutputStream baos =
										new ByteArrayOutputStream();
								thumbnail.compress(
										Bitmap.CompressFormat.JPEG, 100, baos);
								fout.write(baos.toByteArray());
								if (thumbnail != source) {
									thumbnail.recycle();
								}
								source.recycle();
							}
						}
					}
				}
			}
		} catch (Exception e) {
			Log.e("Decompress", "unzip", e);
		}
		return outputFile;
	}

	public static void decompressImageFile(File file, File outputDir,
			String fileName, LoadImageListener loadImageListener) {
		try {
			try (ZipFile zipFile = new ZipFile(file)) {
				String path = outputDir.getAbsolutePath() + File.separator;
				String zipName = fileName.substring(path.length());
				ZipEntry ze = zipFile.getEntry(
						Utils.stringToAbsolutePath(zipName));
				if (ze == null) {
					return;
				}
				File outputFile = new File(outputDir.getAbsolutePath()
						+ File.separator
						+ Utils.absolutePathToString(ze.getName()));

				if (!outputFile.exists()) {
					Log.d("DEBUG", "Extract file: " + outputFile);
					try (FileOutputStream fout =
							new FileOutputStream(outputFile);
							InputStream zin = zipFile.getInputStream(ze)) {
						byte[] buffer = new byte[4096];
						int count;
						while ((count = zin.read(buffer)) != -1) {
							fout.write(buffer, 0, count);
						}
					}

					if (loadImageListener != null) {
						loadImageListener.onLoadImage(
								outputFile.getAbsolutePath());
					}
				} else {
					Log.d("DEBUG", "Do not extract file: " + outputFile);
				}
			}

		} catch (Exception e) {
			Log.e("Decompress", "unzip", e);
		}

	}

	public static ArrayList<String> getAllImagesNamesFromFile(File file,
			File outputDir) {
		ArrayList<String> fileNames = new ArrayList<String>();
		try {
			ZipInputStream zis = new ZipInputStream(new FileInputStream(file));
			try {
				ZipEntry ze;
				while ((ze = zis.getNextEntry()) != null) {

					if (!ze.isDirectory()
							&& Utils.isSupportedFile(ze.getName(),
									AppConstant.IMAGE_EXTN)) {
						fileNames.add(outputDir.getAbsolutePath()
								+ File.separator
								+ Utils.absolutePathToString(ze.getName()));
					}
				}
			} finally {
				zis.close();
			}
		} catch (Exception e) {
			Log.e("Decompress", "unzip", e);
		}
		Collections.sort(fileNames);
		return fileNames;

	}

}
