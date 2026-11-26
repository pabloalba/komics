package net.kaleidos.comicsmagic.adapter;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import net.kaleidos.comicsmagic.R;
import net.kaleidos.comicsmagic.helper.Utils;
import net.kaleidos.comicsmagic.model.ComicEntry;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

public class ComicAdapter extends BaseAdapter {
	private ArrayList<ComicEntry> files;
	private boolean canGoUp;
	private final SharedPreferences preferences;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final ThreadPoolExecutor thumbnailExecutor =
			new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
					new ArrayBlockingQueue<Runnable>(32));
	private final Map<String, ArrayList<ImageView>> pendingThumbnails =
			new HashMap<String, ArrayList<ImageView>>();
	private volatile boolean closed;

	public void setFiles(ArrayList<ComicEntry> files) {
		this.files = files;
	}

	private final Utils utils;

	public ComicAdapter(ArrayList<ComicEntry> files,
			boolean canGoUp, Utils utils, SharedPreferences preferences) {
		this.files = files;
		this.canGoUp = canGoUp;
		this.utils = utils;
		this.preferences = preferences;
	}

	@Override
	public View getView(int position, View convertView, ViewGroup parent) {
		LayoutInflater inflater = LayoutInflater.from(parent.getContext());
		View gridView = convertView == null
				? inflater.inflate(R.layout.comic_file, parent, false)
				: convertView;
		// set value into textview
		TextView textView = (TextView) gridView
				.findViewById(R.id.grid_item_label);
		// set image based on selected text
		ImageView imageView = (ImageView) gridView
				.findViewById(R.id.grid_item_image);

		if (isUpItem(position)) {
			// Add a "go up" special folder
			imageView.setTag("up");
			textView.setText("..");
			imageView.setImageResource(R.drawable.back);

		} else {
			ComicEntry file = files.get(position - (canGoUp ? 1 : 0));
			String uri = file.getUri();

			textView.setText(file.getName());
			imageView.setTag(uri);
			imageView.setImageResource(file.isDirectory()
					? R.drawable.folder : R.drawable.comic);
			String md5Name = Utils.md5(uri);
			if (preferences.getBoolean("readed_" + md5Name, false)) {
				textView.setTextColor(Color.GRAY);
			} else {
				textView.setTextColor(Color.WHITE);
			}
			if (file.isDirectory()) {
				imageView.setImageResource(R.drawable.folder);
			} else {
				if (preferences.getBoolean("showFrontPages", true)) {
					loadThumbnail(file, uri, imageView);
				}
			}
		}

		return gridView;
	}

	private void loadThumbnail(final ComicEntry entry, final String key,
			final ImageView imageView) {
		synchronized (pendingThumbnails) {
			ArrayList<ImageView> waiting = pendingThumbnails.get(key);
			if (waiting != null) {
				if (!waiting.contains(imageView)) {
					waiting.add(imageView);
				}
				return;
			}
			waiting = new ArrayList<ImageView>();
			waiting.add(imageView);
			pendingThumbnails.put(key, waiting);
		}

		try {
			thumbnailExecutor.execute(new Runnable() {
				@Override
				public void run() {
					File preview = null;
					Bitmap decoded = null;
					try {
						preview = utils.getFirstImageFile(entry.getDocument());
						decoded = preview == null ? null
								: BitmapFactory.decodeFile(
										preview.getAbsolutePath());
					} catch (RuntimeException ignored) {
					}
					final Bitmap thumbnail = decoded;
					mainHandler.post(new Runnable() {
						@Override
						public void run() {
							ArrayList<ImageView> targets;
							synchronized (pendingThumbnails) {
								targets = pendingThumbnails.remove(key);
							}
							if (targets == null) {
								if (thumbnail != null) {
									thumbnail.recycle();
								}
								return;
							}
							boolean displayed = false;
							for (ImageView target : targets) {
								if (!closed && key.equals(target.getTag())
										&& thumbnail != null) {
									target.setImageBitmap(thumbnail);
									displayed = true;
								}
							}
							if (thumbnail != null && !displayed) {
								thumbnail.recycle();
							}
						}
					});
				}
			});
		} catch (RejectedExecutionException e) {
			synchronized (pendingThumbnails) {
				pendingThumbnails.remove(key);
			}
		}
	}

	public void close() {
		closed = true;
		thumbnailExecutor.shutdownNow();
		synchronized (pendingThumbnails) {
			pendingThumbnails.clear();
		}
		mainHandler.removeCallbacksAndMessages(null);
	}

	@Override
	public int getCount() {
		return files.size() + (canGoUp ? 1 : 0);
	}

	@Override
	public Object getItem(int position) {
		return isUpItem(position) ? null
				: files.get(position - (canGoUp ? 1 : 0));
	}

	@Override
	public long getItemId(int position) {
		return position;
	}

	public boolean isUpItem(int position) {
		return canGoUp && position == 0;
	}

	public void changeModelList(ArrayList<ComicEntry> files,
			boolean canGoUp) {
		this.files = files;
		this.canGoUp = canGoUp;
		notifyDataSetChanged();
	}

}
