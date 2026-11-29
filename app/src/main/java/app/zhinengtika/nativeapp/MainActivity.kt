package app.zhinengtika.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import app.zhinengtika.nativeapp.data.BackupViewModel
import app.zhinengtika.nativeapp.data.OfflineStudyViewModel
import app.zhinengtika.nativeapp.ui.AppRoot
import app.zhinengtika.nativeapp.ui.ZhiNengTiKaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val backupModel = ViewModelProvider(this)[BackupViewModel::class.java]
        val studyModel = ViewModelProvider(this)[OfflineStudyViewModel::class.java]
        setContent {
            ZhiNengTiKaTheme {
                AppRoot(applicationContext, backupModel, studyModel)
            }
        }
    }
}
