package net.kaleidos.comicsmagic;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.documentfile.provider.DocumentFile;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import android.annotation.SuppressLint;
import net.kaleidos.comicsmagic.adapter.ComicAdapter;
import net.kaleidos.comicsmagic.helper.AppConstant;
import net.kaleidos.comicsmagic.helper.Utils;
import net.kaleidos.comicsmagic.model.ComicEntry;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.GridView;
import android.widget.TextView;
import android.widget.Toast;

public class SelectComicActivity extends ComponentActivity {
	private static final int REQUEST_COMICS_FOLDER = 41;
	private static final String PREF_BASE_FOLDER_URI = "baseFolderUri";

	private GridView gridView;
	private TextView folderStatus;
	private Utils utils;
	private ArrayList<ComicEntry> files = new ArrayList<ComicEntry>();
	private DocumentFile baseFolder;
	private DocumentFile currentFolder;
	private DocumentFile currentComic;
	private ProgressDialog progressDialog;
	private SharedPreferences preferences;
	private SharedPreferences.Editor editPreferences;
	private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private int loadRequestId;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_select_comic);
		applySystemBarInsets();

		gridView = (GridView) findViewById(R.id.gridView1);
		folderStatus = (TextView) findViewById(R.id.folder_status);
		Button chooseFolderButton = (Button) findViewById(R.id.choose_folder);
		chooseFolderButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				chooseBaseFolder();
			}
		});

		gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
			@Override
			public void onItemClick(AdapterView<?> parent, View view,
					int position, long id) {
				openItem(position);
			}
		});
		gridView.setOnItemLongClickListener(
				new AdapterView.OnItemLongClickListener() {
					@Override
					public boolean onItemLongClick(AdapterView<?> parent,
							View view, int position, long id) {
						if (adapter() != null && !adapter().isUpItem(position)) {
							showDeleteDialog((ComicEntry) adapter()
									.getItem(position));
						}
						return true;
					}
				});
		getOnBackPressedDispatcher().addCallback(this,
				new OnBackPressedCallback(true) {
					@Override
					public void handleOnBackPressed() {
						if (!isAtBaseFolder()) {
							navigateUp();
						} else {
							setEnabled(false);
							getOnBackPressedDispatcher().onBackPressed();
						}
					}
				});

		utils = new Utils(this);
		preferences = getSharedPreferences("comicsMagic", MODE_PRIVATE);
		editPreferences = preferences.edit();

		String baseUriString = preferences.getString(PREF_BASE_FOLDER_URI, null);
		if (baseUriString == null) {
			showFolderNotSelected();
		} else {
			restoreFolderAccess(Uri.parse(baseUriString));
		}
	}

	private void applySystemBarInsets() {
		WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
		final View root = findViewById(R.id.content_root);
		final int left = root.getPaddingLeft();
		final int top = root.getPaddingTop();
		final int right = root.getPaddingRight();
		final int bottom = root.getPaddingBottom();
		ViewCompat.setOnApplyWindowInsetsListener(root,
				(view, windowInsets) -> {
					Insets insets = windowInsets.getInsets(
							WindowInsetsCompat.Type.systemBars()
									| WindowInsetsCompat.Type.displayCutout());
					view.setPadding(left + insets.left, top + insets.top,
							right + insets.right, bottom + insets.bottom);
					return WindowInsetsCompat.CONSUMED;
				});
		ViewCompat.requestApplyInsets(root);
	}

	private ComicAdapter adapter() {
		return gridView.getAdapter() instanceof ComicAdapter
				? (ComicAdapter) gridView.getAdapter() : null;
	}

	private void showFolderNotSelected() {
		baseFolder = null;
		currentFolder = null;
		gridView.setVisibility(View.GONE);
		folderStatus.setVisibility(View.VISIBLE);
		folderStatus.setText(R.string.choose_folder_hint);
	}

	private void restoreFolderAccess(Uri baseUri) {
		try {
			baseFolder = DocumentFile.fromTreeUri(getApplicationContext(),
					baseUri);
			// Resume at the granted root. Child DocumentFile instances returned
			// by this tree retain the correct parent relationship during browsing.
			currentFolder = baseFolder;
			if (baseFolder == null || currentFolder == null
					|| !isWithinBaseFolder(currentFolder)) {
				throw new SecurityException("Selected folder is unavailable");
			}
			openDirectory(currentFolder);
		} catch (SecurityException e) {
			clearFolderGrant();
			showFolderAccessLost();
		} catch (RuntimeException e) {
			clearFolderGrant();
			showFolderAccessLost();
		}
	}

	private void showFolderAccessLost() {
		gridView.setVisibility(View.GONE);
		folderStatus.setVisibility(View.VISIBLE);
		folderStatus.setText(R.string.folder_access_lost);
	}

	private void clearFolderGrant() {
		String uriString = preferences.getString(PREF_BASE_FOLDER_URI, null);
		if (uriString != null) {
			try {
				getContentResolver().releasePersistableUriPermission(
						Uri.parse(uriString),
						Intent.FLAG_GRANT_READ_URI_PERMISSION
								| Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
			} catch (SecurityException ignored) {
			}
		}
		editPreferences.remove(PREF_BASE_FOLDER_URI);
		editPreferences.apply();
		baseFolder = null;
		currentFolder = null;
	}

	private void chooseBaseFolder() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION
				| Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
				| Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
		startActivityForResult(intent, REQUEST_COMICS_FOLDER);
	}

	@Override
	@SuppressLint("WrongConstant")
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode != REQUEST_COMICS_FOLDER || resultCode != RESULT_OK
				|| data == null || data.getData() == null) {
			return;
		}

		Uri treeUri = data.getData();
		int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		try {
			getContentResolver().takePersistableUriPermission(treeUri, flags);
			baseFolder = DocumentFile.fromTreeUri(getApplicationContext(),
					treeUri);
			if (baseFolder == null) {
				throw new IOException("The selected location is not a folder");
			}
			String previousUri = preferences.getString(PREF_BASE_FOLDER_URI,
					null);
			if (previousUri != null && !previousUri.equals(treeUri.toString())) {
				try {
					getContentResolver().releasePersistableUriPermission(
							Uri.parse(previousUri),
							Intent.FLAG_GRANT_READ_URI_PERMISSION
									| Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
				} catch (SecurityException ignored) {
				}
			}
			currentFolder = baseFolder;
			editPreferences.putString(PREF_BASE_FOLDER_URI,
					treeUri.toString());
			editPreferences.apply();
			openDirectory(currentFolder);
		} catch (Exception e) {
			Toast.makeText(this, R.string.folder_read_error,
					Toast.LENGTH_LONG).show();
			showFolderNotSelected();
		}
	}

	private void openItem(int position) {
		ComicAdapter currentAdapter = adapter();
		if (currentAdapter == null) {
			return;
		}
		if (currentAdapter.isUpItem(position)) {
			navigateUp();
			return;
		}

		ComicEntry selected = (ComicEntry) currentAdapter.getItem(position);
		if (selected == null
				|| !isWithinBaseFolder(selected.getDocument())) {
			return;
		}
		if (selected.isDirectory()) {
			openDirectory(selected.getDocument());
		} else if (selected.getName() != null
				&& Utils.isSupportedFile(selected.getName(),
						AppConstant.COMIC_EXTN)) {
			currentComic = selected.getDocument();
			openComic();
		}
	}

	private void navigateUp() {
		if (currentFolder == null || isAtBaseFolder()) {
			return;
		}
		DocumentFile parent = currentFolder.getParentFile();
		if (parent != null && isWithinBaseFolder(parent)) {
			openDirectory(parent);
		}
	}

	private boolean isAtBaseFolder() {
		return baseFolder == null || currentFolder == null
				|| baseFolder.getUri().equals(currentFolder.getUri());
	}

	private boolean isWithinBaseFolder(DocumentFile document) {
		if (baseFolder == null || document == null) {
			return false;
		}
		DocumentFile ancestor = document;
		for (int depth = 0; ancestor != null && depth < 128; depth++) {
			if (baseFolder.getUri().equals(ancestor.getUri())) {
				return true;
			}
			ancestor = ancestor.getParentFile();
		}
		return false;
	}

	private void openDirectory(DocumentFile folder) {
		if (folder == null || !isWithinBaseFolder(folder)) {
			return;
		}
		currentFolder = folder;
		final int requestId = ++loadRequestId;
		showProgress(R.string.loading_comics);
		ioExecutor.execute(new Runnable() {
			@Override
			public void run() {
				final ArrayList<ComicEntry> result =
						new ArrayList<ComicEntry>();
				final boolean[] failed = new boolean[] { false };
				final String[] folderName = new String[] { null };
				try {
					if (!folder.canRead()) {
						throw new SecurityException("Folder is not readable");
					}
					folderName[0] = folder.getName();
					for (DocumentFile child : folder.listFiles()) {
						boolean isDirectory = child.isDirectory();
						String name = child.getName();
						if (isDirectory
								|| Utils.isSupportedFile(name,
										AppConstant.COMIC_EXTN)) {
							result.add(new ComicEntry(child, name,
									isDirectory));
						}
					}
					Collections.sort(result,
							new Comparator<ComicEntry>() {
								@Override
								public int compare(ComicEntry first,
										ComicEntry second) {
									if (first.isDirectory()
											!= second.isDirectory()) {
										return first.isDirectory() ? -1 : 1;
									}
									String firstName = first.getName() == null
											? "" : first.getName();
									String secondName = second.getName() == null
											? "" : second.getName();
									return firstName.compareToIgnoreCase(
											secondName);
								}
							});
				} catch (Exception e) {
					failed[0] = true;
				}

				mainHandler.post(new Runnable() {
					@Override
					public void run() {
						if (requestId != loadRequestId || isFinishing()) {
							return;
						}
						dismissProgress();
						if (failed[0]) {
							Toast.makeText(SelectComicActivity.this,
									R.string.folder_read_error,
									Toast.LENGTH_LONG).show();
						}
						files = result;
						boolean canGoUp = !isAtBaseFolder();
						if (adapter() == null) {
							gridView.setAdapter(new ComicAdapter(files, canGoUp,
									utils, preferences));
						} else {
							adapter().changeModelList(files, canGoUp);
						}
						gridView.setVisibility(View.VISIBLE);
						folderStatus.setVisibility(View.VISIBLE);
						folderStatus.setText(folderName[0] == null
								? getString(R.string.no_comics_folder)
								: folderName[0]);
					}
				});
			}
		});
	}

	private void openComic() {
		if (currentComic == null) {
			return;
		}
		final DocumentFile document = currentComic;
		final int requestId = ++loadRequestId;
		showProgress(R.string.loading_comic);
		ioExecutor.execute(new Runnable() {
			@Override
			public void run() {
				File archive = null;
				try {
					archive = utils.getLocalArchiveFile(document, true);
				} catch (Exception ignored) {
				}
				final File loadedArchive = archive;
				mainHandler.post(new Runnable() {
					@Override
					public void run() {
						if (requestId != loadRequestId || isFinishing()) {
							if (loadedArchive != null) {
								Utils.unpinArchive(loadedArchive);
							}
							return;
						}
						dismissProgress();
						if (loadedArchive == null) {
							Toast.makeText(SelectComicActivity.this,
									R.string.folder_read_error,
									Toast.LENGTH_LONG).show();
							return;
						}
						String stableKey = Utils.md5(
								document.getUri().toString());
						Intent intent = new Intent(SelectComicActivity.this,
								FullScreenViewActivity.class);
						intent.putExtra("fileName",
								loadedArchive.getAbsolutePath());
						intent.putExtra("md5Name", stableKey);
						try {
							startActivity(intent);
						} catch (RuntimeException e) {
							Utils.unpinArchive(loadedArchive);
							Toast.makeText(SelectComicActivity.this,
									R.string.folder_read_error,
									Toast.LENGTH_LONG).show();
						}
					}
				});
			}
		});
	}

	private void showDeleteDialog(final ComicEntry entry) {
		if (entry == null || !isWithinBaseFolder(entry.getDocument())) {
			return;
		}
		new AlertDialog.Builder(this)
				.setTitle(R.string.delete_item_title)
				.setMessage(getString(R.string.delete_item_message,
						entry.getName()))
				.setPositiveButton(android.R.string.ok,
						new DialogInterface.OnClickListener() {
							@Override
							public void onClick(DialogInterface dialog,
									int which) {
								deleteEntry(entry);
							}
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void deleteEntry(final ComicEntry entry) {
		final int requestId = ++loadRequestId;
		showProgress(R.string.deleting_comic);
		ioExecutor.execute(new Runnable() {
			@Override
			public void run() {
				final boolean deleted = entry.getDocument().delete();
				mainHandler.post(new Runnable() {
					@Override
					public void run() {
						if (requestId != loadRequestId || isFinishing()) {
							return;
						}
						dismissProgress();
						Toast.makeText(SelectComicActivity.this,
								getString(deleted
										? R.string.delete_item_success
										: R.string.delete_item_failed,
										entry.getName()),
								Toast.LENGTH_SHORT).show();
						if (deleted) {
							openDirectory(currentFolder);
						}
					}
				});
			}
		});
	}
	private void showProgress(int messageId) {
		dismissProgress();
		progressDialog = ProgressDialog.show(this, "", getString(messageId),
				true);
	}

	private void dismissProgress() {
		if (progressDialog != null && progressDialog.isShowing()) {
			progressDialog.dismiss();
		}
		progressDialog = null;
	}

	public void reloadFilesList() {
		if (currentFolder != null) {
			openDirectory(currentFolder);
		}
	}

	@Override
	protected void onDestroy() {
		loadRequestId++;
		ioExecutor.shutdownNow();
		dismissProgress();
		ComicAdapter currentAdapter = adapter();
		if (currentAdapter != null) {
			currentAdapter.close();
			gridView.setAdapter(null);
		}
		super.onDestroy();
	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		MenuInflater inflater = getMenuInflater();
		inflater.inflate(R.menu.menu_select_comic, menu);
		MenuItem chooseFolder = menu.add(Menu.NONE, R.id.choose_folder_menu,
				Menu.NONE, R.string.choose_comics_folder);
		chooseFolder.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
		boolean showFrontPages = preferences.getBoolean("showFrontPages", true);
		menu.findItem(R.id.show_front_pages).setChecked(showFrontPages);
		return true;
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		int id = item.getItemId();
		if (id == R.id.choose_folder_menu) {
			chooseBaseFolder();
		} else if (id == R.id.show_front_pages) {
			boolean showFrontPages = !item.isChecked();
			item.setChecked(showFrontPages);
			editPreferences.putBoolean("showFrontPages", showFrontPages);
			editPreferences.apply();
			reloadFilesList();
		} else {
			Utils.saveFitPreferenceFromMenu(item, editPreferences);
		}
		return true;
	}

	@Override
	public boolean onPrepareOptionsMenu(Menu menu) {
		super.onPrepareOptionsMenu(menu);
		Utils.markSelectedItemAsChecked(menu, preferences);
		return true;
	}
}
