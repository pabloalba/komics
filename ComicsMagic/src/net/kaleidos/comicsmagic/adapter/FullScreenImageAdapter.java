package net.kaleidos.comicsmagic.adapter;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import net.kaleidos.comicsmagic.R;
import net.kaleidos.comicsmagic.components.TouchImageView;
import net.kaleidos.comicsmagic.helper.AppConstant;
import net.kaleidos.comicsmagic.helper.Utils;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.OnTouchListener;
import android.view.ViewGroup;
import android.widget.LinearLayout;

public class FullScreenImageAdapter extends PagerAdapter {

	private final Activity _activity;
	private final ArrayList<String> _imagePaths;
	private LayoutInflater inflater;
	private TouchImageView imgDisplay;
	private int fitStyle = AppConstant.FIT_WIDTH;
	private final OnTouchListener onTouchListener;
	private final ExecutorService imageExecutor = Executors
			.newFixedThreadPool(2);
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private volatile boolean closed;
	String currentComic;
	Utils utils;

	public int getFitStyle() {
		return fitStyle;
	}

	public void setFitStyle(int fitStyle) {
		this.fitStyle = fitStyle;
		// imgDisplay.setFitStyle(fitStyle);
	}

	// constructor
	public FullScreenImageAdapter(Activity activity, String currentComic,
			ArrayList<String> imagePaths, int fitStyle,
			OnTouchListener onTouchListener) {
		this._activity = activity;
		this._imagePaths = imagePaths;
		this.fitStyle = fitStyle;
		this.currentComic = currentComic;
		this.onTouchListener = onTouchListener;
		utils = new Utils(activity.getApplicationContext());
	}

	@Override
	public int getCount() {
		return this._imagePaths.size();
	}

	@Override
	public boolean isViewFromObject(View view, Object object) {
		return view == ((LinearLayout) object);
	}

	@Override
	public Object instantiateItem(ViewGroup container, int position) {

		inflater = (LayoutInflater) _activity
				.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
		View viewLayout = inflater.inflate(R.layout.layout_fullscreen_image,
				container, false);
		imgDisplay = (TouchImageView) viewLayout.findViewById(R.id.imgDisplay);
		imgDisplay.setBackgroundColor(Color.BLACK);
		// imgDisplay.setFitStyle(fitStyle);
		imgDisplay.setMaxZoom(6f);

		imgDisplay.setExternalTouchListener(onTouchListener);
		imgDisplay.setFitStyle(fitStyle);

		imgDisplay.setTag("imgDisplay" + position);
		imgDisplay.setCurrentImagePath("");

		final String fileName = _imagePaths.get(position);
		imgDisplay.setCurrentImagePath(fileName);
		loadImage(fileName, imgDisplay);

		((ViewPager) container).addView(viewLayout);

		return viewLayout;
	}

	private void loadImage(final String fileName,
			final TouchImageView imageView) {
		if (closed) {
			return;
		}
		final int requestedWidth = Math.max(1,
				_activity.getResources().getDisplayMetrics().widthPixels * 2);
		final int requestedHeight = Math.max(1,
				_activity.getResources().getDisplayMetrics().heightPixels * 2);
		try {
			imageExecutor.execute(new Runnable() {
			@Override
			public void run() {
				Bitmap bitmap = null;
				try {
					File imageFile = new File(fileName);
					if (!imageFile.isFile()) {
						utils.decompressImageFile(currentComic, fileName, null);
					}
					imageFile = new File(fileName);
					if (imageFile.isFile()) {
						bitmap = Utils.decodeSampledBitmapFromFile(
								imageFile.getAbsolutePath(), requestedWidth,
								requestedHeight);
					}
				} catch (RuntimeException ignored) {
				}

				final Bitmap loadedBitmap = bitmap;
				mainHandler.post(new Runnable() {
					@Override
					public void run() {
						if (!closed
								&& fileName.equals(
										imageView.getCurrentImagePath())) {
							imageView.setImageBitmap(loadedBitmap);
						} else if (loadedBitmap != null) {
							loadedBitmap.recycle();
						}
					}
				});
			}
			});
		} catch (RejectedExecutionException ignored) {
		}
	}

	public void close() {
		closed = true;
		imageExecutor.shutdownNow();
		mainHandler.removeCallbacksAndMessages(null);
	}

	public TouchImageView getTouchImageView() {
		return imgDisplay;
	}

	@Override
	public void destroyItem(ViewGroup container, int position, Object object) {
		View view = (View) object;
		TouchImageView imageView =
				(TouchImageView) view.findViewById(R.id.imgDisplay);
		if (imageView != null) {
			imageView.setImageDrawable(null);
			imageView.setCurrentImagePath("");
		}
		((ViewPager) container).removeView((LinearLayout) object);

	}

}
