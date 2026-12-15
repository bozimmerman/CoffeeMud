package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.XMLLibrary.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.lang.reflect.Method;
import java.util.*;

/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/
/**
 * Lets the monger run an auction house, listing items for sellers on timed
 * auctions, or acting as an anonymous agent during live auctions.
 */
public class Auctioneering extends Merchant implements Auctioneer
{
	public Auctioneering()
	{
		super();
		super.whatIsSoldMask = ShopKeeper.DEAL_AUCTIONEER;
	}

	@Override
	public String ID()
	{
		return "Auctioneering";
	}

	private final static String	localizedName	= CMLib.lang().L("Auctioneering");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "AUCTIONEER", "AUCTIONEERING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MOVEMENT;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
	}

	@Override
	protected int canAffectCode()
	{
		return Ability.CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
	}

	@Override
	protected boolean skipMerchantInvoke()
	{
		return true;
	}

	protected boolean			open			= false;
	protected boolean			liveMode		= false;
	protected int				durationDays	= 1;
	protected double			fee				= 0.0;
	protected String			houseName		= "";
	protected Map<String,Double> listingFees	= new SHashtable<String,Double>();
	protected String			liveSellerName	= "";
	protected String			liveItemName	= "";
	protected String			liveCurrency	= "";
	protected String			liveHighBidderName = "";
	protected double			liveBid			= 0.0;
	protected double			liveHighBid		= 0.0;
	protected boolean			liveActive		= false;
	protected transient Item	liveItemRef		= null;
	protected transient AuctionData lastMsgData = null;

	@Override
	public boolean isAutoInvoked()
	{
		return true;
	}

	@Override
	public boolean canBeUninvoked()
	{
		return false;
	}

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and auctioneer XML/colh=XML).. ])";
	}

	@Override
	public String auctionHouse()
	{
		if((houseName == null)||(houseName.length() == 0))
		{
			final MOB merchantM = deriveMerchant(null);
			if(merchantM != null)
				houseName = merchantM.Name()+"'s Auction House";
			else
				return "";
		}
		return houseName;
	}

	@Override
	public void setAuctionHouse(final String named)
	{
		houseName = (named == null) ? "" : named;
	}

	protected double getListingFee()
	{
		return (timedListingPrice() >= 0.0) ? timedListingPrice() : fee;
	}

	@Override
	public double timedListingPrice()
	{
		return fee;
	}

	@Override
	public void setTimedListingPrice(final double d)
	{
		fee = d;
	}

	@Override
	public double timedListingPct()
	{
		return 0.0;
	}

	@Override
	public void setTimedListingPct(final double d)
	{
	}

	@Override
	public double timedFinalCutPct()
	{
		return 0.0;
	}

	@Override
	public void setTimedFinalCutPct(final double d)
	{
	}

	@Override
	public int maxTimedAuctionDays()
	{
		return durationDays;
	}

	@Override
	public void setMaxTimedAuctionDays(final int d)
	{
		if(d > 0)
			durationDays = d;
	}

	@Override
	public int minTimedAuctionDays()
	{
		return 1;
	}

	@Override
	public void setMinTimedAuctionDays(final int d)
	{
	}

	@Override
	public double liveListingPrice()
	{
		return fee;
	}

	@Override
	public void setLiveListingPrice(final double d)
	{
		fee = d;
	}

	@Override
	public double liveFinalCutPct()
	{
		return 0.0;
	}

	@Override
	public void setLiveFinalCutPct(final double d)
	{
	}

	@Override
	public void mergeAuctioneerPolicy(final Auctioneer auction)
	{
		final AuctionPolicy defaults = (AuctionPolicy)CMClass.getCommon("DefaultAuctionPolicy");
		final double tp = ((auction != null)&&(auction.timedListingPrice() >= 0.0)) ? auction.timedListingPrice() : defaults.timedListingPrice();
		final double tpct = ((auction != null)&&(auction.timedListingPct() >= 0.0)) ? auction.timedListingPct() : defaults.timedListingPct();
		final double tcut = ((auction != null)&&(auction.timedFinalCutPct() >= 0.0)) ? auction.timedFinalCutPct() : defaults.timedFinalCutPct();
		final int tmax = ((auction != null)&&(auction.maxTimedAuctionDays() >= 0)) ? auction.maxTimedAuctionDays() : defaults.maxTimedAuctionDays();
		final int tmin = ((auction != null)&&(auction.minTimedAuctionDays() >= 0)) ? auction.minTimedAuctionDays() : defaults.minTimedAuctionDays();
		final double lp = ((auction != null)&&(auction.liveListingPrice() >= 0.0)) ? auction.liveListingPrice() : defaults.liveListingPrice();
		final double lcut = ((auction != null)&&(auction.liveFinalCutPct() >= 0.0)) ? auction.liveFinalCutPct() : defaults.liveFinalCutPct();
		setTimedListingPrice(tp);
		setTimedListingPct(tpct);
		setTimedFinalCutPct(tcut);
		setMaxTimedAuctionDays(tmax);
		setMinTimedAuctionDays(tmin);
		setLiveListingPrice(lp);
		setLiveFinalCutPct(lcut);
	}

	@Override
	public CoffeeShop getShop()
	{
		final CoffeeShop shop = ((CoffeeShop)CMClass.getCommon("AuctionCoffeeShop")).build(this);
		shop.addStoreInventory(null);
		return shop;
	}

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<AUCTIONEER>");
		str.append(CMLib.xml().convertXMLtoTag("AOPEN", open));
		str.append(CMLib.xml().convertXMLtoTag("ALIVE", liveMode));
		str.append(CMLib.xml().convertXMLtoTag("ADAYS", durationDays));
		str.append(CMLib.xml().convertXMLtoTag("AFEE", String.valueOf(fee)));
		str.append(CMLib.xml().convertXMLtoTag("AHOUSE", houseName));
		str.append(CMLib.xml().convertXMLtoTag("ALSELLER", liveSellerName));
		str.append(CMLib.xml().convertXMLtoTag("ALITEM", liveItemName));
		str.append(CMLib.xml().convertXMLtoTag("ALCUR", liveCurrency));
		str.append(CMLib.xml().convertXMLtoTag("ALBIDDER", liveHighBidderName));
		str.append(CMLib.xml().convertXMLtoTag("ALBID", String.valueOf(liveBid)));
		str.append(CMLib.xml().convertXMLtoTag("ALHIGH", String.valueOf(liveHighBid)));
		str.append(CMLib.xml().convertXMLtoTag("ALACTIVE", liveActive));
		for(final Map.Entry<String,Double> entry : listingFees.entrySet())
		{
			if((entry.getKey() == null)||(entry.getValue() == null))
				continue;
			str.append("<ALISTING>");
			str.append(CMLib.xml().convertXMLtoTag("AKEY", entry.getKey()));
			str.append(CMLib.xml().convertXMLtoTag("AFEED", String.valueOf(entry.getValue().doubleValue())));
			str.append("</ALISTING>");
		}
		str.append("</AUCTIONEER>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		boolean newOpen = false;
		boolean newLive = false;
		int newDays = 1;
		double newFee = 0.0;
		String newHouse = "";
		String newSeller = "";
		String newItem = "";
		String newCur = "";
		String newBidder = "";
		double newBid = 0.0;
		double newHigh = 0.0;
		boolean newActive = false;
		final Map<String,Double> newFees = new SHashtable<String,Double>();
		if((text != null)&&(text.length() > 0))
		{
			final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
			if(xmlV != null)
			{
				final List<XMLTag> aeV = CMLib.xml().getContentsFromPieces(xmlV, "AUCTIONEER");
				if(aeV != null)
				{
					for(final XMLTag tag : aeV)
					{
						if((tag == null)||(tag.contents() == null))
							continue;
						if(tag.tag().equalsIgnoreCase("ALISTING"))
						{
							final String key = tag.getValFromPieces("AKEY");
							final String feeStr = tag.getValFromPieces("AFEED");
							if((key != null)&&(feeStr != null)&&(feeStr.length() > 0))
								newFees.put(key, Double.valueOf(CMath.s_double(feeStr)));
						}
					}
					final String openStr = CMLib.xml().getValFromPieces(aeV, "AOPEN");
					if(openStr != null)
						newOpen = CMath.s_bool(openStr);
					final String liveStr = CMLib.xml().getValFromPieces(aeV, "ALIVE");
					if(liveStr != null)
						newLive = CMath.s_bool(liveStr);
					final String daysStr = CMLib.xml().getValFromPieces(aeV, "ADAYS");
					if((daysStr != null)&&(CMath.s_int(daysStr) > 0))
						newDays = CMath.s_int(daysStr);
					final String feeStr = CMLib.xml().getValFromPieces(aeV, "AFEE");
					if(feeStr != null)
						newFee = CMath.s_double(feeStr);
					final String houseStr = CMLib.xml().getValFromPieces(aeV, "AHOUSE");
					if(houseStr != null)
						newHouse = houseStr;
					final String sellerStr = CMLib.xml().getValFromPieces(aeV, "ALSELLER");
					if(sellerStr != null)
						newSeller = sellerStr;
					final String itemStr = CMLib.xml().getValFromPieces(aeV, "ALITEM");
					if(itemStr != null)
						newItem = itemStr;
					final String curStr = CMLib.xml().getValFromPieces(aeV, "ALCUR");
					if(curStr != null)
						newCur = curStr;
					final String bidderStr = CMLib.xml().getValFromPieces(aeV, "ALBIDDER");
					if(bidderStr != null)
						newBidder = bidderStr;
					final String bidStr = CMLib.xml().getValFromPieces(aeV, "ALBID");
					if(bidStr != null)
						newBid = CMath.s_double(bidStr);
					final String highStr = CMLib.xml().getValFromPieces(aeV, "ALHIGH");
					if(highStr != null)
						newHigh = CMath.s_double(highStr);
					final String activeStr = CMLib.xml().getValFromPieces(aeV, "ALACTIVE");
					if(activeStr != null)
						newActive = CMath.s_bool(activeStr);
				}
			}
		}
		open = newOpen;
		liveMode = newLive;
		durationDays = newDays;
		fee = newFee;
		houseName = newHouse;
		liveSellerName = newSeller;
		liveItemName = newItem;
		liveCurrency = newCur;
		liveHighBidderName = newBidder;
		liveBid = newBid;
		liveHighBid = newHigh;
		liveActive = newActive;
		listingFees = newFees;
	}

	protected Auctioneering getBaseAbility(final MOB mob)
	{
		if(mob == null)
			return null;
		final Ability A = mob.fetchAbility(ID());
		if(A instanceof Auctioneering)
			return (Auctioneering)A;
		if(this instanceof Auctioneering)
			return (Auctioneering)this;
		return null;
	}

	protected void copyState(final Auctioneering src, final Auctioneering dst)
	{
		dst.open = src.open;
		dst.liveMode = src.liveMode;
		dst.durationDays = src.durationDays;
		dst.fee = src.fee;
		dst.houseName = src.houseName;
		dst.listingFees.clear();
		if(src.listingFees != null)
			dst.listingFees.putAll(src.listingFees);
		dst.liveSellerName = src.liveSellerName;
		dst.liveItemName = src.liveItemName;
		dst.liveCurrency = src.liveCurrency;
		dst.liveHighBidderName = src.liveHighBidderName;
		dst.liveBid = src.liveBid;
		dst.liveHighBid = src.liveHighBid;
		dst.liveActive = src.liveActive;
		dst.liveItemRef = src.liveItemRef;
	}

	protected String listingKey(final String sellerName, final String itemName, final long tickDown)
	{
		return sellerName+"|"+itemName+"|"+tickDown;
	}

	protected String parseBidString(final String targetMessage)
	{
		if(targetMessage != null)
		{
			final int x = targetMessage.indexOf('\'');
			if(x >= 0)
			{
				final int y = targetMessage.indexOf('\'', x+1);
				if(y > x)
					return targetMessage.substring(x+1, y);
			}
		}
		return null;
	}

	protected void sendUnsold(final MOB auctioneer, final String sellerName, final Item item, final String currency, final double feeD)
	{
		if((auctioneer == null)||(item == null))
			return;
		//final String house = (auctioneer instanceof Auctioneer) ? ((Auctioneer)auctioneer).auctionHouse() : auctioneer.Name()+"'s Auction House";
		final String shortFee = CMLib.beanCounter().nameCurrencyShort(currency, feeD);
		PostOffice P = null;
		for(final Enumeration<PostOffice> e = CMLib.city().postOffices(); e.hasMoreElements();)
		{
			P = e.nextElement();
			if(P != null)
				break;
		}
		MOB seller = CMLib.players().getPlayer(sellerName);
		if(seller == null)
			seller = CMLib.players().getLoadPlayerAllHosts(sellerName);
		if(P != null)
		{
			P.addToBox(sellerName, item, "Auction house of "+auctioneer.Name(), sellerName, System.currentTimeMillis(), 0.0);
			if(auctioneer.isMine(item))
				auctioneer.delItem(item);
			if(feeD > 0.0)
			{
				CMLib.coffeeShops().returnMoney(auctioneer, currency, -feeD);
				final double low = CMLib.beanCounter().getLowestDenomination(currency);
				final long coins = Math.max(1, Math.round(feeD / low));
				final Coins C = CMLib.beanCounter().makeCurrency(currency, low, coins);
				if(C != null)
					P.addToBox(sellerName, C, "Auction house of "+auctioneer.Name(), sellerName, System.currentTimeMillis(), 0.0);
			}
			if(seller != null)
			{
				CMLib.coffeeShops().auctionNotify(seller,
					L("Auction house of @x1 has ended with no buyers. Your @x2 and the listed fee of @x3 have been mailed to you.", auctioneer.Name(), item.name(), shortFee),
					item.Name());
			}
		}
		else
		{
			if(!auctioneer.isMine(item))
			{
				item.unWear();
				auctioneer.addItem(item);
			}
			if(seller != null)
			{
				CMLib.coffeeShops().auctionNotify(seller,
					L("Auction house of @x1 has ended with no buyers. Your @x2 has been returned to @x1, who also holds the listed fee of @x3.",
						auctioneer.Name(), item.name(), shortFee),
					item.Name());
			}
		}
	}

	@Override
	protected boolean isActive(final MOB mob)
	{
		final Auctioneering base = getBaseAbility(mob);
		if((base == null)||(!base.open))
			return false;
		return super.isActive(mob);
	}

	@Override
	public boolean autoInvocation(final MOB mob, final boolean force)
	{
		final boolean res = super.autoInvocation(mob, force);
		if(res)
		{
			final Auctioneering base = getBaseAbility(mob);
			final Ability eff = mob.fetchEffect(ID());
			if((base != null)&&(eff instanceof Auctioneering)&&(eff != base))
			{
				copyState(base, (Auctioneering)eff);
				if(base.open)
					((Auctioneering)eff).makeActive(mob);
			}
		}
		return res;
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(!super.tick(ticking, tickID))
			return false;
		final MOB merchantM = deriveMerchant(null);
		if(merchantM == null)
			return true;
		final Auctioneering base = getBaseAbility(merchantM);
		if((base == null)||(!base.open))
			return true;
		if(base.liveMode&&base.liveActive)
		{
			AuctionData live = null;
			try
			{
				final Command C = CMClass.getCommand("Auction");
				if(C != null)
				{
					final Method m = C.getClass().getDeclaredMethod("getLiveData");
					m.setAccessible(true);
					final Object o = m.invoke(C);
					if(o instanceof AuctionData)
						live = (AuctionData)o;
				}
			}
			catch(final Exception e)
			{
				live = null;
			}
			if((live != null)
			&&(live.getAuctioningMob() == merchantM)
			&&(live.getAuctionedItem() != null))
			{
				base.liveBid = live.getBid();
				base.liveHighBid = live.getHighBid();
				base.liveCurrency = live.getCurrency();
				base.liveItemName = live.getAuctionedItem().Name();
				if(live.getHighBidderMob() != null)
					base.liveHighBidderName = live.getHighBidderMob().Name();
				else
					base.liveHighBidderName = "";
				base.liveItemRef = live.getAuctionedItem();
				return true;
			}
			if((live != null)
			&&(live.getAuctioningMob() == null)
			&&((live.getHighBidderMob() != null)||(live.getAuctionState() != 0)))
			{
				final Item returned = base.liveItemRef;
				final double feeD = base.getListingFee();
				base.liveActive = false;
				base.liveItemRef = null;
				sendUnsold(merchantM, base.liveSellerName, returned, base.liveCurrency, feeD);
			}
			else
			if((base.liveHighBidderName.length() > 0)
			&&(!base.liveHighBidderName.equalsIgnoreCase(merchantM.Name()))
			&&(base.liveItemRef != null))
			{
				final AuctionPolicy rates = (AuctionPolicy)CMClass.getCommon("DefaultAuctionPolicy");
				final double houseCut = Math.floor(base.liveBid * rates.liveFinalCutPct());
				final double finalAmount = base.liveBid - houseCut;
				MOB seller = CMLib.players().getPlayer(base.liveSellerName);
				if(seller == null)
					seller = CMLib.players().getLoadPlayerAllHosts(base.liveSellerName);
				if(seller != null)
				{
					CMLib.coffeeShops().returnMoney(merchantM, base.liveCurrency, -finalAmount);
					CMLib.coffeeShops().returnMoney(seller, base.liveCurrency, finalAmount);
					CMLib.coffeeShops().auctionNotify(seller,
						L("Your auction for @x1 sold to @x2 for @x3, after the house took a cut of @x4.",
							base.liveItemName, base.liveHighBidderName,
							CMLib.beanCounter().nameCurrencyShort(base.liveCurrency, base.liveBid),
							CMLib.beanCounter().nameCurrencyShort(base.liveCurrency, houseCut)),
						base.liveItemName);
				}
				else
				{
					CMLib.commands().postSay(merchantM, merchantM,
						L("The live auction for @x1 sold for @x2, but @x3 could not be found to pay.",
							base.liveItemName, CMLib.beanCounter().nameCurrencyShort(base.liveCurrency, base.liveBid), base.liveSellerName), true, false);
				}
			}
			else
			{
				final Item returned = base.liveItemRef;
				final double feeD = base.getListingFee();
				base.liveActive = false;
				base.liveItemRef = null;
				sendUnsold(merchantM, base.liveSellerName, returned, base.liveCurrency, feeD);
			}
			base.liveActive = false;
			base.liveSellerName = "";
			base.liveItemName = "";
			base.liveCurrency = "";
			base.liveHighBidderName = "";
			base.liveBid = 0.0;
			base.liveHighBid = 0.0;
			base.liveItemRef = null;
		}
		final long now = System.currentTimeMillis();
		for(final Enumeration<AuctionData> e = CMLib.coffeeShops().getAuctions(null, base.auctionHouse()); e.hasMoreElements();)
		{
			final AuctionData data = e.nextElement();
			if(data.getAuctionTickDown() > now)
				continue;
			final MOB seller = data.getAuctioningMob();
			final String sellerName = (seller == null) ? "" : seller.Name();
			final String itemName = (data.getAuctionedItem() == null) ? "" : data.getAuctionedItem().Name();
			final String key = base.listingKey(sellerName, itemName, data.getAuctionTickDown());
			final Double feeObj = base.listingFees.get(key);
			final double feeD = (feeObj == null) ? base.getListingFee() : feeObj.doubleValue();
			if(now > (data.getAuctionTickDown() + TimeManager.MILI_MONTH))
			{
				if(data.getHighBidderMob() != null)
				{
					final MOB bidder = data.getHighBidderMob();
					CMLib.coffeeShops().returnMoney(bidder, data.getCurrency(), data.getHighBid());
					CMLib.coffeeShops().auctionNotify(bidder,
						L("Your auction for @x1 has been canceled due to inactivity, and your bid of @x2 has been returned.",
							itemName, CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getHighBid())), itemName);
				}
				CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
				base.listingFees.remove(key);
				base.listingFees.remove("N"+key);
				sendUnsold(merchantM, sellerName, data.getAuctionedItem(), data.getCurrency(), feeD);
				continue;
			}
			if(data.getHighBidderMob() != null)
			{
				final String notifyKey = "N"+key;
				if(!base.listingFees.containsKey(notifyKey))
				{
					base.listingFees.put(notifyKey, Double.valueOf(0.0));
					CMLib.coffeeShops().auctionNotify(data.getAuctioningMob(),
						L("Your auction for @x1 has ended. @x2 won it for @x3 and may claim it with the BUY command.",
							itemName, data.getHighBidderMob().Name(),
							CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getBid())), itemName);
					CMLib.coffeeShops().auctionNotify(data.getHighBidderMob(),
						L("You have won the auction for @x1! Use the BUY command to claim your property.", itemName), itemName);
				}
				continue;
			}
			CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
			base.listingFees.remove(key);
			base.listingFees.remove("N"+key);
			sendUnsold(merchantM, sellerName, data.getAuctionedItem(), data.getCurrency(), feeD);
		}
		return true;
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if(merchantM == null)
			return super.okMessage(myHost, msg);
		final MOB mob = msg.source();
		final Auctioneering base = getBaseAbility(merchantM);
		if((base == null)||(!isActive(merchantM)))
		{
			if((msg.amITarget(merchantM)||msg.amITarget(affected))
			&&((msg.targetMinor() == CMMsg.TYP_GIVE)
				||(msg.targetMinor() == CMMsg.TYP_SELL)
				||(msg.targetMinor() == CMMsg.TYP_BUY)
				||(msg.targetMinor() == CMMsg.TYP_BID)))
				return false;
			return super.okMessage(myHost, msg);
		}
		if(msg.amITarget(merchantM)||msg.amITarget(affected))
		{
			switch(msg.targetMinor())
			{
			case CMMsg.TYP_GIVE:
			case CMMsg.TYP_SELL:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					return false;
				if(!(msg.tool() instanceof Item))
				{
					CMLib.commands().postSay(merchantM, mob, L("I can't seem to auction that."), true, false);
					return false;
				}
				final Item I = (Item)msg.tool();
				if(mob.isMonster())
					return false;
				if((I instanceof Container)
				&&(((Container)I).hasContent()))
				{
					CMLib.commands().postSay(merchantM, mob, L("You need to empty @x1 before you can auction it.", I.name()), true, false);
					return false;
				}
				if(!I.amWearingAt(Wearable.IN_INVENTORY))
				{
					CMLib.commands().postSay(merchantM, mob, L("You need to remove @x1 before you can auction it.", I.name()), true, false);
					return false;
				}
				if(!mob.isMine(I))
				{
					CMLib.commands().postSay(merchantM, mob, L("You don't have @x1 to auction.", I.name()), true, false);
					return false;
				}
				if(base.liveMode)
				{
					if(base.liveActive)
					{
						CMLib.commands().postSay(merchantM, mob, L("A live auction is already in progress."), true, false);
						return false;
					}
					try
					{
						final Command C = CMClass.getCommand("Auction");
						if(C != null)
						{
							final Method m = C.getClass().getDeclaredMethod("getLiveData");
							m.setAccessible(true);
							final Object o = m.invoke(C);
							if((o instanceof AuctionData)
							&&(((AuctionData)o).getAuctionedItem() != null)
							&&(((AuctionData)o).getAuctioningMob() != null))
							{
								CMLib.commands().postSay(merchantM, mob, L("A live auction is already in progress."), true, false);
								return false;
							}
						}
					}
					catch(final Exception e)
					{
					}
				}
				if(mob.session() == null)
					return false;
				int days = 1;
				if(!base.liveMode)
				{
					final int minDays = 1;
					final int maxDays = (base.durationDays > 0) ? base.durationDays : 1;
					try
					{
						days = CMath.s_int(mob.session().prompt(L("How many days? (@x1-@x2) : ", ""+minDays, ""+maxDays), ""+maxDays));
					}
					catch(final Exception e)
					{
						return false;
					}
					if((days < minDays)||(days > maxDays))
					{
						CMLib.commands().postSay(merchantM, mob, L("I can't auction it for @x1 days.", ""+days), true, false);
						return false;
					}
				}
				final double feeD = base.getListingFee();
				final String cur = CMLib.beanCounter().getCurrency(merchantM);
				final double deposit = feeD;
				if(CMLib.beanCounter().getTotalAbsoluteValue(mob, cur) < deposit)
				{
					CMLib.commands().postSay(merchantM, mob,
						L("You don't have the @x1 listing fee.", CMLib.beanCounter().nameCurrencyShort(cur, feeD)), true, false);
					return false;
				}
				try
				{
					if(!mob.session().confirm(L("This will cost a listing fee of @x1. Are you sure (y/N)? ", CMLib.beanCounter().nameCurrencyShort(cur, feeD)), "y"))
						return false;
				}
				catch(final Exception e)
				{
					return false;
				}
				final AuctionData data = (AuctionData)CMClass.getCommon("DefaultAuction");
				data.setAuctionedItem(I);
				data.setAuctioningMob(mob);
				data.setCurrency(cur);
				final Area A = CMLib.map().areaLocation(merchantM);
				final long hoursInDay = (A != null && A.getTimeObj() != null) ? A.getTimeObj().getHoursInDay() : 24;
				data.setAuctionTickDown(System.currentTimeMillis() + (days * hoursInDay * CMProps.getMillisPerMudHour()) + 60000);
				data.setBid(0.0);
				data.setHighBid(0.0);
				data.setBuyOutPrice(-1.0);
				lastMsgData = data;
				return true;
			}
			case CMMsg.TYP_BID:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					return false;
				if(!CMLib.coffeeShops().ignoreIfNecessary(mob, getFinalIgnoreMask(), merchantM))
					return false;
				if(!(msg.tool() instanceof Item))
					return false;
				if(((Physical)msg.tool()).phyStats().level() > mob.phyStats().level())
				{
					CMLib.commands().postSay(merchantM, mob, L("That's too advanced for you, I'm afraid."), true, false);
					return false;
				}
				final String bidStr = parseBidString(msg.targetMessage());
				if(bidStr == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("I can't seem to do business with you."), true, false);
					return false;
				}
				String itemName = msg.tool().name();
				if((((Item)msg.tool()).expirationDate() > 0)&&(((Item)msg.tool()).expirationDate() < 1000))
					itemName += "."+((Item)msg.tool()).expirationDate();
				AuctionData data = CMLib.coffeeShops().fetchAuctionByItemName(itemName, base.auctionHouse());
				if(data == null)
					data = CMLib.coffeeShops().fetchAuctionByItemName(msg.tool().name(), base.auctionHouse());
				if(data == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("That's not up for auction."), true, false);
					return false;
				}
				if(data.getAuctioningMob() == mob)
				{
					CMLib.commands().postSay(merchantM, mob, L("You can't bid on your own auction."), true, false);
					return false;
				}
				if(System.currentTimeMillis() >= data.getAuctionTickDown())
				{
					if(data.getHighBidderMob() == mob)
					{
						CMLib.commands().postSay(merchantM, mob, L("You have won this auction -- use the BUY command to complete the transaction."), true, false);
						return false;
					}
					CMLib.commands().postSay(merchantM, mob, L("That auction is closed."), true, false);
					return false;
				}
				final Triad<String,Double,Long> bidAmts = CMLib.english().parseMoneyStringSDL(mob, bidStr, data.getCurrency());
				if(bidAmts != null)
				{
					final String myCurrency = bidAmts.first;
					final double myDenomination = bidAmts.second.doubleValue();
					final long myCoins = bidAmts.third.longValue();
					final double bid = CMath.mul(myCoins, myDenomination);
					if(!CMLib.beanCounter().isCurrencyMatch(myCurrency, data.getCurrency()))
					{
						final String currencyName = CMLib.beanCounter().getDenominationName(data.getCurrency());
						CMLib.commands().postSay(merchantM, mob, L("This auction is being handled in @x1.", currencyName), true, false);
						return false;
					}
					if(CMLib.beanCounter().getTotalAbsoluteValue(mob, data.getCurrency()) < bid)
					{
						final String currencyName = CMLib.beanCounter().getDenominationName(data.getCurrency());
						CMLib.commands().postSay(merchantM, mob, L("You don't have enough @x1 on hand to cover your bid.", currencyName), true, false);
						return false;
					}
					if((data.getBuyOutPrice() > 0.0)&&(bid >= data.getBuyOutPrice()))
					{
						CMLib.commands().postSay(merchantM, mob, L("That bid is at or above the buy-now price. Use the BUY command instead."), true, false);
						return false;
					}
				}
				else
				{
					CMLib.commands().postSay(merchantM, mob,
						L("I can't accept '@x1' as a bid. This auction is in @x2.", bidStr,
							CMLib.beanCounter().getDenominationName(data.getCurrency())), true, false);
					return false;
				}
				return true;
			}
			case CMMsg.TYP_BUY:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					return false;
				if(!CMLib.coffeeShops().ignoreIfNecessary(mob, getFinalIgnoreMask(), merchantM))
					return false;
				if(!(msg.tool() instanceof Item))
					return false;
				if(!msg.tool().okMessage(myHost, msg))
					return false;
				if(((Physical)msg.tool()).phyStats().level() > mob.phyStats().level())
				{
					CMLib.commands().postSay(merchantM, mob, L("That's too advanced for you, I'm afraid."), true, false);
					return false;
				}
				String itemName = msg.tool().name();
				if((((Item)msg.tool()).expirationDate() > 0)&&(((Item)msg.tool()).expirationDate() < 1000))
					itemName += "."+((Item)msg.tool()).expirationDate();
				AuctionData data = CMLib.coffeeShops().fetchAuctionByItemName(itemName, base.auctionHouse());
				if(data == null)
					data = CMLib.coffeeShops().fetchAuctionByItemName(msg.tool().name(), base.auctionHouse());
				if(data == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("That's not up for auction."), true, false);
					return false;
				}
				if(data.getAuctioningMob() == mob)
				{
					if(mob.session() == null)
						return false;
					try
					{
						if(!mob.session().confirm(L("Cancel your auction for @x1 (y/N)? ", data.getAuctionedItem().name()), "y"))
							return false;
					}
					catch(final Exception e)
					{
						return false;
					}
					return true;
				}
				if(System.currentTimeMillis() >= data.getAuctionTickDown())
				{
					if(data.getHighBidderMob() != mob)
					{
						CMLib.commands().postSay(merchantM, mob, L("That auction is closed."), true, false);
						return false;
					}
					return true;
				}
				if(data.getBuyOutPrice() <= 0.0)
				{
					CMLib.commands().postSay(merchantM, mob, L("This item cannot be bought out."), true, false);
					return false;
				}
				if(CMLib.beanCounter().getTotalAbsoluteValue(mob, data.getCurrency()) < data.getBuyOutPrice())
				{
					final String currencyName = CMLib.beanCounter().getDenominationName(data.getCurrency());
					CMLib.commands().postSay(merchantM, mob, L("You don't have enough @x1 on hand to buy that.", currencyName), true, false);
					return false;
				}
				return true;
			}
			case CMMsg.TYP_VALUE:
			case CMMsg.TYP_VIEW:
			case CMMsg.TYP_LIST:
				return super.okMessage(myHost, msg);
			default:
				break;
			}
		}
		return super.okMessage(myHost, msg);
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if(merchantM == null)
		{
			super.executeMsg(myHost, msg);
			return;
		}
		final MOB mob = msg.source();
		final Auctioneering base = getBaseAbility(merchantM);
		if((base == null)||(!isActive(merchantM)))
		{
			super.executeMsg(myHost, msg);
			return;
		}
		if(msg.amITarget(merchantM)||msg.amITarget(affected))
		{
			switch(msg.targetMinor())
			{
			case CMMsg.TYP_GIVE:
			case CMMsg.TYP_SELL:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					break;
				final AuctionData data = lastMsgData;
				if((data == null)||(mob.isMonster())||(data.getAuctioningMob() != mob))
				{
					lastMsgData = null;
					CMLib.commands().postSay(merchantM, mob, L("I'm confused. Please try to SELL again."), true, false);
					break;
				}
				lastMsgData = null;
				final double curVal = CMLib.beanCounter().getLowestDenomination(data.getCurrency());
				final String curName = CMLib.beanCounter().getDenominationName(data.getCurrency(), curVal);
				CMLib.commands().postSay(merchantM, mob, L("What would you like your opening price to be (in @x1)?", curName), true, false);
				final String openPrice;
				try
				{
					openPrice = mob.session().prompt(": ", 30000);
				}
				catch(final Exception e)
				{
					break;
				}
				data.setBid(CMath.s_double(openPrice) * curVal);
				if(data.getBid() < 0.0)
					data.setBid(0.0);
				if(base.liveMode)
					data.setBuyOutPrice(-1.0);
				else
				{
					CMLib.commands().postSay(merchantM, mob, L("What would you like your buy-now price to be (in @x1)?", curName), true, false);
					final String buyPrice;
					try
					{
						buyPrice = mob.session().prompt(": ", 30000);
					}
					catch(final Exception e)
					{
						break;
					}
					data.setBuyOutPrice(CMath.s_double(buyPrice) * curVal);
					if(data.getBuyOutPrice() <= 0.0)
						data.setBuyOutPrice(-1.0);
					else
					if(data.getBuyOutPrice() <= data.getBid())
					{
						CMLib.commands().postSay(merchantM, mob, L("The buy-now price must be higher than the opening price."), true, false);
						break;
					}
				}
				data.setStartTime(System.currentTimeMillis());
				final double feeD = base.getListingFee();
				final String key = base.listingKey(mob.Name(), data.getAuctionedItem().Name(), data.getAuctionTickDown());
				if(base.liveMode)
				{
					final String openCmd = (data.getBid() > 0.0) ? (""+(long)Math.round(data.getBid() / curVal)) : "";
					final List<String> cmds = new ArrayList<String>();
					if(openCmd.length() > 0)
						cmds.add(openCmd);
					final Item item = data.getAuctionedItem();
					mob.delItem(item);
					base.liveItemRef = item;
					base.liveSellerName = mob.Name();
					base.liveItemName = item.Name();
					base.liveCurrency = data.getCurrency();
					base.liveBid = data.getBid();
					base.liveHighBid = 0.0;
					base.liveHighBidderName = "";
					base.liveActive = true;
					CMLib.coffeeShops().returnMoney(mob, data.getCurrency(), -feeD);
					CMLib.coffeeShops().returnMoney(merchantM, data.getCurrency(), feeD);
					try
					{
						final Command C = CMClass.getCommand("Auction");
						if(C != null)
						{
							final Method m = C.getClass().getMethod("doLiveAuction", MOB.class, List.class, Environmental.class);
							m.invoke(C, merchantM, cmds, item);
						}
					}
					catch(final Exception e)
					{
					}
					CMLib.commands().postSay(merchantM, mob,
						L("Your @x1 is now up for live auction. The listing fee was @x2.",
							item.name(), CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), feeD)), true, false);
					break;
				}
				CMLib.coffeeShops().saveAuction(data, base.auctionHouse(), false);
				base.listingFees.put(key, Double.valueOf(feeD));
				CMLib.commands().postChannel(merchantM, "AUCTION",
					L("New @x1 day auction: @x2", ""+data.daysRemaining(mob, merchantM), data.getAuctionedItem().name()), true);
				CMLib.coffeeShops().returnMoney(mob, data.getCurrency(), -feeD);
				CMLib.coffeeShops().returnMoney(merchantM, data.getCurrency(), feeD);
				final String listedName = data.getAuctionedItem().name();
				data.getAuctionedItem().destroy();
				CMLib.commands().postSay(merchantM, mob,
					L("Your auction for @x1 is now open. When it is done, you will receive either your winnings automatically, or the returned item automatically.",
						listedName), true, false);
				break;
			}
			case CMMsg.TYP_BUY:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					break;
				if(!(msg.tool() instanceof Item))
				{
					CMLib.commands().postSay(merchantM, mob, L("I can't seem to auction @x1.", msg.tool().name()), true, false);
					break;
				}
				String itemName = msg.tool().name();
				if((((Item)msg.tool()).expirationDate() > 0)&&(((Item)msg.tool()).expirationDate() < 1000))
					itemName += "."+((Item)msg.tool()).expirationDate();
				AuctionData data = CMLib.coffeeShops().fetchAuctionByItemName(itemName, base.auctionHouse());
				if(data == null)
					data = CMLib.coffeeShops().fetchAuctionByItemName(msg.tool().name(), base.auctionHouse());
				if(data == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("That's not up for auction."), true, false);
					break;
				}
				final String key = base.listingKey((data.getAuctioningMob() == null ? "" : data.getAuctioningMob().Name()), data.getAuctionedItem().Name(), data.getAuctionTickDown());
				final Double feeObj = base.listingFees.get(key);
				final double feeD = (feeObj == null) ? base.getListingFee() : feeObj.doubleValue();
				if(data.getAuctioningMob() == mob)
				{
					if(data.getHighBidderMob() != null)
					{
						CMLib.coffeeShops().returnMoney(data.getHighBidderMob(), data.getCurrency(), data.getHighBid());
						CMLib.coffeeShops().auctionNotify(data.getHighBidderMob(),
							L("The auction for @x1 was canceled by the seller, and your bid has been returned.", data.getAuctionedItem().Name()),
							data.getAuctionedItem().Name());
					}
					CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
					base.listingFees.remove(key);
					base.listingFees.remove("N"+key);
					sendUnsold(merchantM, mob.Name(), data.getAuctionedItem(), data.getCurrency(), feeD);
					CMLib.commands().postSay(merchantM, mob, L("Your auction for @x1 has been canceled.", data.getAuctionedItem().name()), true, false);
					break;
				}
				if((System.currentTimeMillis() >= data.getAuctionTickDown())&&(data.getHighBidderMob() == mob))
				{
					final double houseCut = Math.floor(data.getBid() * base.timedFinalCutPct());
					final double finalAmount = data.getBid() - houseCut;
					CMLib.coffeeShops().returnMoney(data.getAuctioningMob(), data.getCurrency(), finalAmount);
					CMLib.coffeeShops().auctionNotify(data.getAuctioningMob(),
						L("Your auction for @x1 sold to @x2 for @x3, after the house took a cut of @x4.",
							data.getAuctionedItem().name(), mob.Name(),
							CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getBid()),
							CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), houseCut)),
						data.getAuctionedItem().name());
					if((data.getHighBid() - data.getBid()) > 0.0)
					{
						CMLib.commands().postSay(merchantM, mob,
							L("Congratulations, and here is your @x1 in change as well.",
								CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getHighBid() - data.getBid())), true, false);
					}
					else
						CMLib.commands().postSay(merchantM, mob, L("Congratulations!"), true, false);
					CMLib.coffeeShops().returnMoney(mob, data.getCurrency(), data.getHighBid() - data.getBid());
					CMLib.coffeeShops().purchaseItems(data.getAuctionedItem(), new XVector<Environmental>(data.getAuctionedItem()), merchantM, mob);
					if(mob.location() != null)
						mob.location().recoverRoomStats();
					CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
					base.listingFees.remove(key);
					base.listingFees.remove("N"+key);
					break;
				}
				if(System.currentTimeMillis() < data.getAuctionTickDown())
				{
					final double houseCut = Math.floor(data.getBuyOutPrice() * base.timedFinalCutPct());
					final double finalAmount = data.getBuyOutPrice() - houseCut;
					if(data.getHighBidderMob() != null)
					{
						CMLib.coffeeShops().returnMoney(data.getHighBidderMob(), data.getCurrency(), data.getHighBid());
						if(data.getHighBidderMob() != mob)
							CMLib.coffeeShops().auctionNotify(data.getHighBidderMob(),
								L("Your bid for @x1 has been returned because the item was bought at the buy-now price.", data.getAuctionedItem().Name()),
								data.getAuctionedItem().Name());
					}
					CMLib.coffeeShops().returnMoney(data.getAuctioningMob(), data.getCurrency(), finalAmount);
					CMLib.coffeeShops().auctionNotify(data.getAuctioningMob(),
						L("Your auction for @x1 sold to @x2 for @x3, after the house took a cut of @x4.",
							data.getAuctionedItem().name(), mob.Name(),
							CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getBuyOutPrice()),
							CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), houseCut)),
						data.getAuctionedItem().name());
					CMLib.beanCounter().subtractMoney(mob, data.getCurrency(), data.getBuyOutPrice());
					CMLib.coffeeShops().purchaseItems(data.getAuctionedItem(), new XVector<Environmental>(data.getAuctionedItem()), merchantM, mob);
					CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
					base.listingFees.remove(key);
					base.listingFees.remove("N"+key);
				}
				break;
			}
			case CMMsg.TYP_BID:
			{
				if(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
					break;
				if(!(msg.tool() instanceof Item))
					break;
				String itemName = msg.tool().name();
				if((((Item)msg.tool()).expirationDate() > 0)&&(((Item)msg.tool()).expirationDate() < 1000))
					itemName += "."+((Item)msg.tool()).expirationDate();
				AuctionData data = CMLib.coffeeShops().fetchAuctionByItemName(itemName, base.auctionHouse());
				if(data == null)
					data = CMLib.coffeeShops().fetchAuctionByItemName(msg.tool().name(), base.auctionHouse());
				if(data == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("That's not up for auction."), true, false);
					break;
				}
				if(data.getAuctioningMob() == mob)
				{
					CMLib.commands().postSay(merchantM, mob, L("You can't bid on your own auction."), true, false);
					break;
				}
				final String bidStr = parseBidString(msg.targetMessage());
				if(bidStr == null)
				{
					CMLib.commands().postSay(merchantM, mob, L("I can't seem to do business with you."), true, false);
					break;
				}
				final Triad<String,Double,Long> bidAmts = CMLib.english().parseMoneyStringSDL(mob, bidStr, data.getCurrency());
				if(bidAmts == null)
				{
					CMLib.commands().postSay(merchantM, mob,
						L("I can't accept '@x1' as a bid. This auction is in @x2.", bidStr,
							CMLib.beanCounter().getDenominationName(data.getCurrency())), true, false);
					break;
				}
				final String myCurrency = bidAmts.first;
				final double myDenomination = bidAmts.second.doubleValue();
				final long myCoins = bidAmts.third.longValue();
				final double bid = CMath.mul(myCoins, myDenomination);
				final MOB oldBidder = data.getHighBidderMob();
				final double oldBid = data.getBid();
				final double oldMaxBid = data.getHighBid();
				final String[] resp = CMLib.coffeeShops().bid(mob, bid, myCurrency, data, data.getAuctionedItem(), new Vector<String>(0));
				if(resp != null)
				{
					if(resp[0] != null)
						mob.tell(resp[0]);
					if((resp[1] != null)&&(oldBidder != null))
						CMLib.coffeeShops().auctionNotify(oldBidder, resp[1], data.getAuctionedItem().name());
				}
				if((oldBid != data.getBid())||(oldMaxBid != data.getHighBid()))
					CMLib.coffeeShops().saveAuction(data, base.auctionHouse(), true);
				break;
			}
			case CMMsg.TYP_VALUE:
				CMLib.commands().postSay(merchantM, mob,
					L("That's for the people to decide. Why don't you use the SELL command and see what you can get?"), true, false);
				break;
			case CMMsg.TYP_VIEW:
			{
				if(msg.tool() instanceof Item)
				{
					String itemName = msg.tool().name();
					if((((Item)msg.tool()).expirationDate() > 0)&&(((Item)msg.tool()).expirationDate() < 1000))
						itemName += "."+((Item)msg.tool()).expirationDate();
					AuctionData data = CMLib.coffeeShops().fetchAuctionByItemName(itemName, base.auctionHouse());
					if(data == null)
						data = CMLib.coffeeShops().fetchAuctionByItemName(msg.tool().name(), base.auctionHouse());
					if(data == null)
						CMLib.commands().postSay(merchantM, mob, L("That's not up for auction."), true, false);
					else
					{
						final String price = CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getBid());
						final String buyOut = (data.getBuyOutPrice() <= 0.0) ? null : CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getBuyOutPrice());
						final StringBuilder str = new StringBuilder(
							L("Interested in @x2? Here is some information for you: @x1\n\r\n\rThe current bid on @x2 is @x3. Use the BID command to place your own bid. ",
								CMLib.coffeeShops().getViewDescription(mob, msg.tool(), viewFlags()), msg.tool().name(), price));
						if(buyOut != null)
							str.append(L("You may also buy this item immediately for @x1 by using the BUY command.", buyOut));
						CMLib.commands().postSay(merchantM, mob, str.toString(), true, false);
					}
				}
				break;
			}
			case CMMsg.TYP_LIST:
			{
				if(CMLib.flags().isAliveAwakeMobileUnbound(mob, true))
				{
					final String forMask = CMLib.coffeeShops().getListForMask(msg.targetMessage());
					final String s = CMLib.coffeeShops().getAuctionInventory(merchantM, mob, base, forMask);
					if(s.length() > 0)
						mob.tell(s);
				}
				break;
			}
			default:
				super.executeMsg(myHost, msg);
				break;
			}
		}
		else
			super.executeMsg(myHost, msg);
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final String first = commands.size() > 0 ? commands.get(0) : "";
		final Auctioneering openEffect = (mob.fetchEffect(ID()) instanceof Auctioneering) ? (Auctioneering)mob.fetchEffect(ID()) : null;
		if(first.equalsIgnoreCase("stop"))
		{
			final Auctioneering base = getBaseAbility(mob);
			if((base == null)||(!base.open))
			{
				mob.tell(L("Your auction house is not open."));
				return false;
			}
			if(base.liveMode&&base.liveActive)
			{
				final Item returned = base.liveItemRef;
				final String sellerName = base.liveSellerName;
				final String liveCurrency = base.liveCurrency;
				final double feeD = base.getListingFee();
				base.liveActive = false;
				base.liveItemRef = null;
				if(openEffect != null)
				{
					openEffect.liveActive = false;
					openEffect.liveItemRef = null;
				}
				mob.doCommand(CMParms.parse("AUCTION CLOSE"), MUDCmdProcessor.METAFLAG_FORCED);
				sendUnsold(mob, sellerName, returned, liveCurrency, feeD);
				base.liveSellerName = "";
				base.liveItemName = "";
				base.liveCurrency = "";
				base.liveHighBidderName = "";
				base.liveBid = 0.0;
				base.liveHighBid = 0.0;
			}
			for(final Enumeration<AuctionData> e = CMLib.coffeeShops().getAuctions(null, base.auctionHouse()); e.hasMoreElements();)
			{
				final AuctionData data = e.nextElement();
				final String sellerName = (data.getAuctioningMob() == null) ? "" : data.getAuctioningMob().Name();
				final String itemName = (data.getAuctionedItem() == null) ? "" : data.getAuctionedItem().Name();
				final String key = base.listingKey(sellerName, itemName, data.getAuctionTickDown());
				final Double feeObj = base.listingFees.get(key);
				final double feeD = (feeObj == null) ? base.getListingFee() : feeObj.doubleValue();
				base.listingFees.remove(key);
				base.listingFees.remove("N"+key);
				if(data.getHighBidderMob() != null)
				{
					final MOB bidder = data.getHighBidderMob();
					CMLib.coffeeShops().returnMoney(bidder, data.getCurrency(), data.getHighBid());
					CMLib.coffeeShops().auctionNotify(bidder,
						L("The auction for @x1 was canceled, and your bid of @x2 has been returned.",
							itemName, CMLib.beanCounter().nameCurrencyShort(data.getCurrency(), data.getHighBid())), itemName);
				}
				CMLib.database().DBDeleteJournal(base.auctionHouse(), data.getAuctionDBKey());
				sendUnsold(mob, sellerName, data.getAuctionedItem(), data.getCurrency(), feeD);
			}
			base.open = false;
			base.liveActive = false;
			base.listingFees.clear();
			if(openEffect != null)
			{
				openEffect.open = false;
				openEffect.liveActive = false;
				openEffect.listingFees.clear();
			}
			for(final Enumeration<Ability> a = mob.effects(); a.hasMoreElements();)
			{
				final Ability A = a.nextElement();
				if((A instanceof ShopKeeper)&&(!A.ID().equals(ID())))
				{
					mob.delEffect(A);
					mob.addPriorityEffect(A);
					break;
				}
			}
			mob.recoverPhyStats();
			mob.tell(L("You close your auction house."));
			return true;
		}
		if(first.equalsIgnoreCase("list"))
		{
			final Auctioneering base = getBaseAbility(mob);
			if((base == null)||(!base.open)||(!isActive(mob)))
			{
				mob.tell(L("Your auction house is not open."));
				return false;
			}
			mob.tell(L("Your auction house charges a listing fee of @x1 and runs @x2 day timed auctions@x3.",
				CMLib.beanCounter().nameCurrencyShort(CMLib.beanCounter().getCurrency(mob), base.getListingFee()),
				""+base.durationDays, base.liveMode ? L(" and live auctions") : ""));
			final String s = CMLib.coffeeShops().getAuctionInventory(mob, mob, base, null);
			if(s.length() > 0)
				mob.tell(s);
			return true;
		}
		final double newFee = CMath.s_double(first);
		boolean newLive = false;
		int newDays = 1;
		if((!CMath.isNumber(first))||(newFee < 0.0))
		{
			mob.tell(L("Usage: AUCTIONEER <fee> [number of days|LIVE|TIME]"));
			return false;
		}
		if(commands.size() > 1)
		{
			final String rest = CMParms.combine(commands, 1).trim();
			if(rest.equalsIgnoreCase("live"))
				newLive = true;
			else
			if(rest.equalsIgnoreCase("time"))
				newDays = 1;
			else
			{
				final String[] parts = rest.split("\\s+");
				final int d = CMath.s_int(parts.length > 0 ? parts[0] : "");
				if(d <= 0)
				{
					mob.tell(L("'@x1' is not a valid number of days.", rest));
					return false;
				}
				newDays = d;
			}
		}
		final Room R = mob.location();
		if(R == null)
			return false;
		final Auctioneering current = getBaseAbility(mob);
		if((current != null)&&current.open&&current.liveActive)
		{
			mob.tell(L("You cannot change your auction house during a live auction."));
			return false;
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		final CMMsg msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS,
			auto ? "" : L("<S-NAME> set(s) up an auction house."));
		if(success)
		{
			if(R.okMessage(mob, msg))
			{
				R.send(mob, msg);
				final boolean wasOpen = (current != null) && current.open;
				open = true;
				liveMode = newLive;
				durationDays = newDays;
				fee = newFee;
				houseName = mob.Name()+"'s Auction House";
				if(!wasOpen)
				{
					listingFees.clear();
					liveActive = false;
				}
				Auctioneering effA = openEffect;
				if(effA == null)
				{
					effA = (Auctioneering)copyOf();
					copyState(this, effA);
					mob.addEffect(effA);
				}
				else
					copyState(this, effA);
				effA.makeActive(mob);
				mob.tell(L("You open your auction house, charging a listing fee of @x1@x2.",
					CMLib.beanCounter().nameCurrencyShort(CMLib.beanCounter().getCurrency(mob), newFee),
					newLive ? L(" for live auctions") : L(" with @x1 day timed auctions", ""+newDays)));
			}
		}
		else
			return beneficialVisualFizzle(mob, null, L("<S-NAME> can't seem to get <S-HIS-HER> auction house in order."));
		return success;
	}
}
