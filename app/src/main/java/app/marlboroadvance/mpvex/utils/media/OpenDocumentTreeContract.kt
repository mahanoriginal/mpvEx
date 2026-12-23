package app.marlboroadvance.mpvex.utils.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContract

class OpenDocumentTreeContract : ActivityResultContract<Uri?, Uri?>() {
  override fun createIntent(context: Context, input: Uri?): Intent {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
    val rootUri = DocumentsContract.buildRootUri(
      "com.android.externalstorage.documents",
      "primary",
    )
    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, rootUri)
    return intent
  }

  override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}
