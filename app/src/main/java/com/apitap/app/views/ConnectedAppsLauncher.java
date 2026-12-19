package com.apitap.app.views;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.widget.Toast;

import com.apitap.app.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/** Opens an independently installed ApiTap companion app. */
public final class ConnectedAppsLauncher {
    private static final String EMPLOYEE_APP_PACKAGE = "com.atapemployeeapp";

    private ConnectedAppsLauncher() {
    }

    public static void openEmployeeApp(Activity activity) {
        Intent launchIntent = activity.getPackageManager().getLaunchIntentForPackage(EMPLOYEE_APP_PACKAGE);
        if (launchIntent != null) {
            try {
                activity.startActivity(launchIntent);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Show the install/update option if the package cannot be opened.
            }
        }

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        android.view.View content = activity.getLayoutInflater().inflate(R.layout.bottom_sheet_employee_app, null);
        content.findViewById(R.id.employee_app_view_store).setOnClickListener(v ->
                Toast.makeText(activity, R.string.employee_app_store_unverified, Toast.LENGTH_LONG).show());
        content.findViewById(R.id.employee_app_not_now).setOnClickListener(v -> dialog.dismiss());
        dialog.setContentView(content);
        dialog.show();
    }
}
