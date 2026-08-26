package com.oldpix.open.beta;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class IllustAdapter extends BaseAdapter {

    public interface OnItemClickListener {
        void onItemClick(Illust illust);
    }

    private final List<Illust> mData = new ArrayList<Illust>();
    private OnItemClickListener mListener;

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

    @Override
    public int getCount() {
        return mData.size();
    }

    @Override
    public Object getItem(int position) {
        return mData.get(position);
    }

    @Override
    public long getItemId(int position) {
        return mData.get(position).id;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_illust, parent, false);
            holder = new ViewHolder();
            holder.image = (ImageView) convertView.findViewById(R.id.image);
            holder.author = (TextView) convertView.findViewById(R.id.author);
            holder.pageCount = (TextView) convertView.findViewById(R.id.page_count);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        final Illust illust = mData.get(position);
        final Context ctx = parent.getContext();
        ImageLoader.loadThumb(illust, holder.image);
        if (new SettingsManager(ctx).getCacheMode() == SettingsManager.CACHE_MODE_HARD) {
            new HardCacheManager(ctx).enqueueCache(illust);
        }
        holder.author.setText(illust.authorName);
        if (illust.pageCount > 1) {
            holder.pageCount.setVisibility(View.VISIBLE);
            holder.pageCount.setText(illust.pageCount + "P");
        } else {
            holder.pageCount.setVisibility(View.GONE);
        }

        convertView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mListener != null) mListener.onItemClick(illust);
            }
        });
        return convertView;
    }

    private static class ViewHolder {
        ImageView image;
        TextView author;
        TextView pageCount;
    }
}
