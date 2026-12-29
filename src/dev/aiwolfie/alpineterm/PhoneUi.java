package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.TextView;

/** Keep tablet typography and the user's Android text scale. */
final class PhoneUi {
    static boolean phone(Context context) {
        return context.getResources().getConfiguration().smallestScreenWidthDp<600;
    }

    static <T extends TextView> T regular(T view) {
        if(phone(view.getContext())) view.setTypeface(view.getResources().getFont(R.font.phone_sans));
        return view;
    }

    static void size(TextView view,float sp) {
        if(phone(view.getContext())) {
            view.setIncludeFontPadding(false);
            sp=PhoneType.compact(sp,view.getResources().getConfiguration().fontScale);
        }
        view.setTextSize(sp);
    }

    static void bold(TextView view) {
        view.setTypeface(phone(view.getContext()) ? view.getResources().getFont(R.font.phone_bold)
                                                  : Typeface.DEFAULT_BOLD);
    }
}
