package com.oldpix.open.beta;

import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class WaterfallAdapter extends BaseAdapter {

    public interface OnItemClickListener {
        void onItemClick(Illust illust);
    }

    private final List<Illust> mData = new ArrayList<Illust>();
    private OnItemClickListener mListener;
    private final int mColumnWidth;
    private final int mColumnCount;

    public WaterfallAdapter(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int screenWidth = dm.widthPixels;
        int spacing = (int) (16 * dm.density);
        boolean isLand = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        mColumnCount = isLand ? 4 : 2;
        mColumnWidth = (screenWidth - spacing) / mColumnCount;
    }

    public void setData(List<Illust> data) {
        mData.clear();
        if (data != null) mData.addAll(data);
        notifyDataSetChanged();
    }

    public void addData(List<Illust> data) {
        if (data == null) return;
        for (Illust illust : data) {
            boolean exists = false;
            for (Illust existing : mData) {
                if (existing.id == illust.id) {
                    exists = true;
                    break;
                }
            }
            if (!exists) mData.add(illust);
        }
        notifyDataSetChanged();
    }

    public void setOnItemClickListener(OnItemClickListener l) {
        mListener = l;
    }

    /**
     * 真实作品数量。getCount() 返回的是瀑布流行数，不能当作品数用。
     */
    public int getIllustCount() {
        return mData.size();
    }

    @Override
    public int getCount() {
        return (mData.size() + mColumnCount - 1) / mColumnCount;
    }

    @Override
    public Object getItem(int position) {
        return null;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_waterfall_row, parent, false);
            holder = new ViewHolder();
            for (int i = 0; i < 4; i++) {
                holder.containers[i] = findFrame(convertView, i);
                holder.images[i] = findImage(convertView, i);
                holder.pageCounts[i] = findPageCount(convertView, i);
            }
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        int start = position * mColumnCount;
        for (int i = 0; i < mColumnCount; i++) {
            int idx = start + i;
            final Illust illust = idx < mData.size() ? mData.get(idx) : null;
            bindItem(holder.containers[i], holder.images[i], holder.pageCounts[i], illust);
        }

        return convertView;
    }

    private FrameLayout findFrame(View root, int index) {
        switch (index) {
            case 0: return (FrameLayout) root.findViewById(R.id.container_0);
            case 1: return (FrameLayout) root.findViewById(R.id.container_1);
            case 2: return (FrameLayout) root.findViewById(R.id.container_2);
            case 3: return (FrameLayout) root.findViewById(R.id.container_3);
            default: return null;
        }
    }

    private ImageView findImage(View root, int index) {
        switch (index) {
            case 0: return (ImageView) root.findViewById(R.id.image_0);
            case 1: return (ImageView) root.findViewById(R.id.image_1);
            case 2: return (ImageView) root.findViewById(R.id.image_2);
            case 3: return (ImageView) root.findViewById(R.id.image_3);
            default: return null;
        }
    }

    private TextView findPageCount(View root, int index) {
        switch (index) {
            case 0: return (TextView) root.findViewById(R.id.page_count_0);
            case 1: return (TextView) root.findViewById(R.id.page_count_1);
            case 2: return (TextView) root.findViewById(R.id.page_count_2);
            case 3: return (TextView) root.findViewById(R.id.page_count_3);
            default: return null;
        }
    }

    private void bindItem(FrameLayout container, ImageView image, TextView pageCount, final Illust illust) {
        if (illust == null || container == null || image == null) {
            if (container != null) {
                container.setVisibility(View.INVISIBLE);
                container.setOnClickListener(null);
            }
            if (image != null) image.setImageDrawable(null);
            if (pageCount != null) pageCount.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        int h = calculateHeight(illust);
        container.getLayoutParams().height = h;
        image.setLayoutParams(new FrameLayout.LayoutParams(mColumnWidth, h));

        final Context ctx = container.getContext();
        final SettingsManager sm = new SettingsManager(ctx);
        final int cacheMode = sm.getCacheMode();

        if (cacheMode == SettingsManager.CACHE_MODE_HARD) {
            // 强力缓存：先存元数据+图片，预览加载复用 loadThumb(Illust) 逻辑
            new HardCacheManager(ctx).enqueueCache(illust);
            if (illust.width > 0 && illust.height > 0 && illust.width < illust.height) {
                image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            } else {
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
            ImageLoader.loadThumb(illust, image);
        } else {
            String url;
            if (illust.width > 0 && illust.height > 0 && illust.width < illust.height) {
                image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                url = illust.imageUrls.isEmpty() ? "" : illust.imageUrls.get(0);
            } else {
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                url = illust.thumbUrls.isEmpty() ? "" : illust.thumbUrls.get(0);
            }
            ImageLoader.loadFit(url, image);
        }

        if (illust.pageCount > 1) {
            pageCount.setVisibility(View.VISIBLE);
            pageCount.setText(illust.pageCount + "P");
        } else {
            pageCount.setVisibility(View.GONE);
        }

        container.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mListener != null) mListener.onItemClick(illust);
            }
        });
    }

    private int calculateHeight(Illust illust) {
        if (illust.width <= 0 || illust.height <= 0) return mColumnWidth;
        if (illust.width >= illust.height) return mColumnWidth;
        return (int) (mColumnWidth * (long) illust.height / illust.width);
    }

    private static class ViewHolder {
        FrameLayout[] containers = new FrameLayout[4];
        ImageView[] images = new ImageView[4];
        TextView[] pageCounts = new TextView[4];
    }
}
